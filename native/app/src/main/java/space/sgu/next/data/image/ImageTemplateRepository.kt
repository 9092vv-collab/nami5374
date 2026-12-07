package space.sgu.next.data.image

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import space.sgu.next.core.platform.PlatformBridge
import space.sgu.next.core.storage.AtomicFileStore
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.boolean
import space.sgu.next.core.storage.obj
import space.sgu.next.core.storage.objList
import space.sgu.next.core.storage.string
import space.sgu.next.data.character.CardFields
import java.io.File

data class SavedImageTemplate(
    val id: String,
    val name: String,
    val presetCount: Int,
    val favorite: Boolean,
    val isBuiltIn: Boolean,
    val data: JsonObject,
)

data class ImageTemplateLibraryState(
    val loading: Boolean = true,
    val templates: List<SavedImageTemplate> = emptyList(),
) {
    val favoriteTemplate: SavedImageTemplate?
        get() = templates.firstOrNull { it.favorite } ?: templates.firstOrNull { it.id == "default" } ?: templates.firstOrNull()
}

/**
 * Shared image preset template library (`files/settings/image-templates.json`)
 * plus bundled SGU built-in templates (단일/다수 × SFW/NSFW).
 */
class ImageTemplateRepository(
    private val libraryFile: File,
) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(ImageTemplateLibraryState(loading = true))
    val state: StateFlow<ImageTemplateLibraryState> = _state.asStateFlow()

    suspend fun refresh() {
        val loaded = mutex.withLock {
            withContext(Dispatchers.IO) {
                val rawText = AtomicFileStore.readTextOrNull(libraryFile)
                val stored = parseStoredItems(rawText)
                val merged = mergeWithBuiltIns(stored)
                ImageTemplateLibraryState(loading = false, templates = merged)
            }
        }
        _state.value = loaded
    }

    suspend fun setFavorite(templateId: String) {
        mutateStored { items ->
            items.map { item ->
                JsonObject(item + ("favorite" to JsonPrimitive(item.string("id") == templateId)))
            }
        }
    }

    suspend fun addTemplate(name: String, data: JsonObject): String {
        val newId = CardFields.shortId("tpl")
        val cleanName = name.trim().ifEmpty { "새 템플릿" }
        val entry = buildJsonObject {
            put("id", newId)
            put("name", cleanName)
            put("favorite", false)
            put("data", JsonObject(data + ("name" to JsonPrimitive(cleanName))))
        }
        mutateStored { it + entry }
        return newId
    }

    suspend fun renameTemplate(templateId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        mutateStored { items ->
            items.map { item ->
                if (item.string("id") != templateId) item
                else {
                    val data = item.obj("data") ?: JsonObject(emptyMap())
                    JsonObject(
                        item + mapOf(
                            "name" to JsonPrimitive(clean),
                            "edited" to JsonPrimitive(true),
                            "data" to JsonObject(data + ("name" to JsonPrimitive(clean))),
                        ),
                    )
                }
            }
        }
    }

    suspend fun deleteTemplate(templateId: String) {
        if (templateId in BUILTIN_IDS || templateId == EMPTY_ID) return
        mutateStored { items -> items.filterNot { it.string("id") == templateId } }
    }

    suspend fun importTemplateJson(rawJson: String): String {
        val obj = JsonCodec.parseObjectOrNull(rawJson) ?: error("올바른 프리셋 템플릿 JSON이 아니에요.")
        val data = obj.obj("data") ?: obj
        if (data["presets"] !is JsonArray) error("프리셋 목록(presets)을 찾지 못했어요.")
        val name = obj.string("name").ifBlank { data.string("name") }.ifBlank { "가져온 템플릿" }
        return addTemplate(name, data)
    }

    fun exportTemplateJson(template: SavedImageTemplate): String = JsonCodec.encode(
        buildJsonObject {
            put("name", template.name)
            put("data", template.data)
        },
    )

    /** Explicitly saves/reflects the currently open characters & presets into [templateId]. */
    suspend fun saveDocumentToTemplate(templateId: String, templateData: JsonObject) {
        mutateStored { items ->
            items.map { item ->
                if (item.string("id") != templateId) item
                else {
                    val name = item.string("name")
                    val nextData = JsonObject(templateData + ("name" to JsonPrimitive(name)))
                    JsonObject(item + mapOf("edited" to JsonPrimitive(true), "data" to nextData))
                }
            }
        }
    }

    /**
     * Updates the blocks of all template characters matching [gender] inside [templateId],
     * marking the template as user-edited so built-in refresh will not overwrite it.
     */
    suspend fun updateTemplateGenderBlocks(
        templateId: String,
        gender: ImageGender,
        blocks: List<ImageTagBlock>,
    ) {
        val serializedBlocks = CharBlockDefaultsRepository.serializeBlocks(blocks)
        mutateStored { items ->
            items.map { item ->
                if (item.string("id") != templateId) return@map item
                val data = item.obj("data") ?: JsonObject(emptyMap())
                val chars = data.objList("characters")
                val updatedChars = if (chars.isEmpty()) {
                    listOf(
                        buildJsonObject {
                            put("id", if (gender == ImageGender.Boy) "c_boy" else "c_girl")
                            put("name", if (gender == ImageGender.Boy) "남자" else "캐릭터 1")
                            put("gender", gender.wireValue)
                            put("blocks", serializedBlocks)
                        },
                    )
                } else {
                    chars.map { c ->
                        val cGender = detectTemplateCharGender(c)
                        if (cGender != gender) c
                        else JsonObject(c + mapOf("gender" to JsonPrimitive(gender.wireValue), "blocks" to serializedBlocks))
                    }
                }
                val nextData = JsonObject(data + ("characters" to JsonArray(updatedChars)))
                JsonObject(item + mapOf("edited" to JsonPrimitive(true), "data" to nextData))
            }
        }
    }

    private fun detectTemplateCharGender(c: JsonObject): ImageGender {
        c.string("gender").takeIf(String::isNotBlank)?.let { return ImageGender.fromWire(it) }
        val blocks = c.objList("blocks")
        for (b in blocks) {
            val n = ImageGenNames.normalize(b.string("name"))
            if (n.startsWith("성별") && ("남" in n || b.string("text").contains("boy", ignoreCase = true))) {
                return ImageGender.Boy
            }
        }
        return ImageGender.Girl
    }

    private suspend fun mutateStored(transform: (List<JsonObject>) -> List<JsonObject>) {
        val updated = mutex.withLock {
            withContext(Dispatchers.IO) {
                val existing = parseStoredItems(AtomicFileStore.readTextOrNull(libraryFile))
                val mergedRaw = mergeRawWithBuiltIns(existing)
                val nextRaw = transform(mergedRaw)
                val wrapper = buildJsonObject {
                    put("items", JsonArray(nextRaw))
                }
                AtomicFileStore.writeTextAtomic(libraryFile, JsonCodec.encode(wrapper))
                ImageTemplateLibraryState(loading = false, templates = parseTemplates(nextRaw))
            }
        }
        _state.value = updated
    }

    private fun parseStoredItems(rawText: String?): List<JsonObject> {
        if (rawText.isNullOrBlank()) return emptyList()
        val obj = JsonCodec.parseObjectOrNull(rawText)
        if (obj != null) return obj.objList("items")
        return JsonCodec.parseArrayOrNull(rawText)?.mapNotNull { it as? JsonObject }.orEmpty()
    }

    private fun mergeRawWithBuiltIns(stored: List<JsonObject>): List<JsonObject> {
        val builtIns = loadBuiltInRawEntries()
        val byId = stored.associateBy { it.string("id") }
        val result = mutableListOf<JsonObject>()

        // Empty template first if missing
        val emptyBuiltIn = builtIns.first { it.string("id") == EMPTY_ID }
        result.add(byId[EMPTY_ID] ?: emptyBuiltIn)

        // Built-in SGU 4 templates (refresh data unless user edited)
        for (bi in builtIns.filter { it.string("id") != EMPTY_ID }) {
            val id = bi.string("id")
            val saved = byId[id]
            if (saved == null) {
                result.add(bi)
            } else if (saved.boolean("edited")) {
                result.add(saved)
            } else {
                result.add(
                    JsonObject(
                        saved + mapOf(
                            "name" to JsonPrimitive(saved.string("name").ifBlank { bi.string("name") }),
                            "data" to (bi.obj("data") ?: JsonObject(emptyMap())),
                        ),
                    ),
                )
            }
        }

        // User-created templates
        val knownIds = builtIns.map { it.string("id") }.toSet()
        for (item in stored) {
            if (item.string("id") !in knownIds) {
                result.add(item)
            }
        }
        return result
    }

    private fun mergeWithBuiltIns(stored: List<JsonObject>): List<SavedImageTemplate> =
        parseTemplates(mergeRawWithBuiltIns(stored))

    private fun parseTemplates(rawList: List<JsonObject>): List<SavedImageTemplate> =
        rawList.map { obj ->
            val id = obj.string("id")
            val data = obj.obj("data") ?: JsonObject(emptyMap())
            val presets = data.objList("presets")
            SavedImageTemplate(
                id = id,
                name = obj.string("name").ifBlank { data.string("name") }.ifBlank { "템플릿" },
                presetCount = presets.size,
                favorite = obj.boolean("favorite"),
                isBuiltIn = id == EMPTY_ID || id in BUILTIN_IDS,
                data = data,
            )
        }

    private fun loadBuiltInRawEntries(): List<JsonObject> {
        val list = mutableListOf<JsonObject>()
        list.add(
            buildJsonObject {
                put("id", EMPTY_ID)
                put("name", "기본 템플릿")
                put("favorite", false)
                put(
                    "data",
                    buildJsonObject {
                        put("name", "기본 템플릿")
                        put("presets", JsonArray(emptyList()))
                    },
                )
            },
        )
        for ((id, assetFile, fallbackName) in BUILTIN_SPECS) {
            val raw = readAsset(assetFile)
            val parsed = JsonCodec.parseObjectOrNull(raw)
            val name = parsed?.string("name")?.takeIf(String::isNotBlank) ?: fallbackName
            list.add(
                buildJsonObject {
                    put("id", id)
                    put("name", name)
                    put("favorite", id == "default")
                    put("data", parsed ?: buildJsonObject { put("name", name); put("presets", JsonArray(emptyList())) })
                },
            )
        }
        return list
    }

    private fun readAsset(fileName: String): String? {
        PlatformBridge.readBundledAssetText?.invoke(fileName)?.let { return it }
        return runCatching {
            javaClass.classLoader?.getResourceAsStream("assets/$fileName")?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        }.getOrNull()
    }

    companion object {
        const val EMPTY_ID = "empty"

        private val BUILTIN_SPECS = listOf(
            Triple("default", "default_template.json", "베이스 템플릿(단일, NSFW)"),
            Triple("sgu_single_sfw", "sgu_single_sfw.json", "베이스 템플릿(단일, SFW)"),
            Triple("sgu_multi_sfw", "sgu_multi_sfw.json", "베이스 템플릿(다수, SFW)"),
            Triple("sgu_multi_nsfw", "sgu_multi_nsfw.json", "베이스 템플릿(다수, NSFW)"),
        )

        private val BUILTIN_IDS = BUILTIN_SPECS.map { it.first }.toSet()
    }
}
