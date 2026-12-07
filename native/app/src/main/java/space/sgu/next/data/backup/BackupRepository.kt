package space.sgu.next.data.backup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import space.sgu.next.core.storage.AtomicFileStore
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.SecretVault
import space.sgu.next.core.storage.longOrNull
import space.sgu.next.core.storage.obj
import space.sgu.next.core.storage.objList
import space.sgu.next.core.storage.string
import space.sgu.next.core.storage.stringList
import space.sgu.next.core.storage.stringOrNull
import space.sgu.next.data.character.CharacterRepository
import space.sgu.next.data.reference.ReferenceRepository
import space.sgu.next.data.settings.SettingsRepository
import java.io.File
import java.util.Base64

data class BackupPreview(
    val providers: Int,
    val models: Int,
    val secrets: Int,
    val characters: Int,
    val references: Int,
    val templates: Int,
    val styles: Int,
    val savedChars: Int,
    val exportedAt: Long?,
)

data class BackupImportReport(
    val providers: Int,
    val models: Int,
    val secrets: Int,
    val characters: Int,
    val references: Int,
    val templates: Int,
    val styles: Int,
    val savedChars: Int,
)

/**
 * Full non-image backup/restore repository, 100% compatible with legacy SGU / Nami next JSON backups.
 *
 * Includes everything except image files:
 * - settings.json (all keys preserved)
 * - _secrets (optional, excludes internal Google Drive OAuth keys)
 * - _characters (card.json, meta.json, workshop.json, imagegen.json, folders.json)
 * - _references (folders.json, index.json, non-image content files; deduplicated on restore)
 * - _templates, _styles, _savedChars (files/settings/ JSON libraries)
 */
class BackupRepository(
    private val filesDir: File,
    private val characterRepository: CharacterRepository,
    private val referenceRepository: ReferenceRepository,
    private val settingsRepository: SettingsRepository,
    private val secretVault: SecretVault,
) {
    private val compactJson = Json { prettyPrint = false }

    suspend fun exportJson(includeSecrets: Boolean = true): String = withContext(Dispatchers.IO) {
        settingsRepository.load()
        secretVault.loadIfNeeded()

        val settingsRoot = settingsRepository.raw.value
        val base = buildSettingsWithSecrets(settingsRoot, includeSecrets)

        val charactersObj = exportCharacters()
        val referencesObj = exportReferences()
        val settingsDir = File(filesDir, "settings")
        val templates = readJsonArray(File(settingsDir, "templates.json"))
        val styles = readJsonArray(File(settingsDir, "art-styles.json"))
        val savedChars = readJsonArray(File(settingsDir, "saved-characters.json"))

        val merged = base.toMutableMap().apply {
            put("_characters", charactersObj)
            put("_references", referencesObj)
            put("_templates", templates)
            put("_styles", styles)
            put("_savedChars", savedChars)
            put(
                "_meta",
                buildJsonObject {
                    put("app", "Nami next")
                    put("exportedAt", System.currentTimeMillis())
                },
            )
        }

        compactJson.encodeToString(JsonElement.serializer(), JsonObject(merged))
    }

    fun inspectBackup(rawJson: String): BackupPreview {
        val obj = JsonCodec.parseObjectOrNull(rawJson) ?: error("올바른 JSON 백업 파일이 아니에요.")
        val looksValid = obj["providers"] is JsonArray ||
            obj["models"] is JsonArray ||
            obj["_characters"] is JsonObject ||
            obj["_references"] is JsonObject
        if (!looksValid) error("Nami next / SGU 백업 형식이 아니에요.")

        val charItems = obj.obj("_characters")?.obj("items")?.size ?: 0
        val refItems = obj.obj("_references")?.objList("items")?.size ?: 0
        val secretCount = obj.obj("_secrets")?.keys?.count { !it.startsWith(SecretVault.INTERNAL_PREFIX) } ?: 0

        return BackupPreview(
            providers = obj.objList("providers").size,
            models = obj.objList("models").size,
            secrets = secretCount,
            characters = charItems,
            references = refItems,
            templates = (obj["_templates"] as? JsonArray)?.size ?: 0,
            styles = (obj["_styles"] as? JsonArray)?.size ?: 0,
            savedChars = (obj["_savedChars"] as? JsonArray)?.size ?: 0,
            exportedAt = obj.obj("_meta")?.longOrNull("exportedAt"),
        )
    }

    /**
     * Restores all non-image data from a backup JSON.
     * Saves a local pre-restore snapshot first (`files/backup-before-restore.json`) for safety.
     */
    suspend fun importJson(rawJson: String): BackupImportReport = withContext(Dispatchers.IO) {
        inspectBackup(rawJson)
        val obj = JsonCodec.parseObjectOrNull(rawJson) ?: error("백업 JSON을 해석할 수 없어요.")

        // Safety snapshot before overwriting local data
        runCatching {
            val preRestore = exportJson(includeSecrets = false)
            AtomicFileStore.writeTextAtomic(File(filesDir, "backup-before-restore.json"), preRestore)
        }

        var secretCount = 0
        obj.obj("_secrets")?.forEach { (id, value) ->
            val plain = (value as? JsonPrimitive)?.contentOrNull
            if (!plain.isNullOrEmpty() && !id.startsWith(SecretVault.INTERNAL_PREFIX)) {
                secretVault.put(id, plain)
                secretCount++
            }
        }

        val charCount = obj.obj("_characters")?.let { importCharacters(it) } ?: 0
        val refCount = obj.obj("_references")?.let { importReferencesDeduplicated(it) } ?: 0

        val settingsDir = File(filesDir, "settings")
        val tplArray = (obj["_templates"] as? JsonArray)?.mapNotNull { it as? JsonObject }
        if (tplArray != null) {
            writeLibraryItems(File(settingsDir, "templates.json"), tplArray)
        }
        val styleArray = (obj["_styles"] as? JsonArray)?.mapNotNull { it as? JsonObject }
        if (styleArray != null) {
            writeLibraryItems(File(settingsDir, "art-styles.json"), styleArray)
        }
        val savedCharsArray = (obj["_savedChars"] as? JsonArray)?.mapNotNull { it as? JsonObject }
        if (savedCharsArray != null) {
            writeLibraryItems(File(settingsDir, "saved-characters.json"), savedCharsArray)
        }

        val settingsKeysToStrip = setOf(
            "_secrets", "_characters", "_references", "_templates",
            "_styles", "_savedChars", "_risuToggles", "_meta",
        )
        val cleanSettings = obj.filterKeys { it !in settingsKeysToStrip }
        settingsRepository.update { target ->
            target.clear()
            target.putAll(cleanSettings)
        }

        characterRepository.refresh()
        referenceRepository.refresh()
        settingsRepository.load()

        BackupImportReport(
            providers = obj.objList("providers").size,
            models = obj.objList("models").size,
            secrets = secretCount,
            characters = charCount,
            references = refCount,
            templates = tplArray?.size ?: 0,
            styles = styleArray?.size ?: 0,
            savedChars = savedCharsArray?.size ?: 0,
        )
    }

    private suspend fun buildSettingsWithSecrets(root: JsonObject, includeSecrets: Boolean): JsonObject {
        if (includeSecrets) {
            val ids = buildSet {
                root.objList("keys").mapNotNull { it.stringOrNull("id") }.forEach(::add)
                root.objList("providers").mapNotNull { it.stringOrNull("keyId") }.forEach(::add)
                secretVault.allIds().forEach(::add)
            }.filter { it.isNotBlank() && !it.startsWith(SecretVault.INTERNAL_PREFIX) }

            val secretsMap = mutableMapOf<String, JsonElement>()
            for (id in ids) {
                secretVault.get(id)?.let { secretsMap[id] = JsonPrimitive(it) }
            }
            return JsonObject(root + ("_secrets" to JsonObject(secretsMap)))
        } else {
            val strippedProviders = buildJsonArray {
                root.objList("providers").forEach { provider ->
                    add(JsonObject(provider + ("keyId" to JsonNull)))
                }
            }
            return JsonObject(
                root + mapOf(
                    "keys" to JsonArray(emptyList()),
                    "providers" to strippedProviders,
                ),
            )
        }
    }

    private suspend fun exportCharacters(): JsonObject {
        val charsRoot = File(filesDir, "characters")
        val itemsMap = mutableMapOf<String, JsonElement>()
        val folderSet = LinkedHashSet<String>()

        val savedFoldersRaw = AtomicFileStore.readTextOrNull(File(charsRoot, "folders.json"))
        JsonCodec.parseArrayOrNull(savedFoldersRaw)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
            ?.forEach(folderSet::add)

        charsRoot.listFiles()
            ?.filter { it.isDirectory && File(it, "card.json").isFile }
            ?.forEach { dir ->
                val one = mutableMapOf<String, JsonElement>()
                for ((key, fileName) in CHAR_TEXT_FILES) {
                    val f = File(dir, fileName)
                    val parsed = JsonCodec.parseObjectOrNull(AtomicFileStore.readTextOrNull(f))
                    if (parsed != null) {
                        one[key] = parsed
                        if (key == "meta") {
                            parsed.string("folder").trim().takeIf(String::isNotEmpty)?.let(folderSet::add)
                        }
                    }
                }
                if ("card" in one) {
                    itemsMap[dir.name] = JsonObject(one)
                }
            }

        return JsonObject(
            mapOf(
                "folders" to JsonArray(folderSet.map(::JsonPrimitive)),
                "items" to JsonObject(itemsMap),
            ),
        )
    }

    private suspend fun importCharacters(obj: JsonObject): Int {
        val charsRoot = File(filesDir, "characters").apply { mkdirs() }
        var count = 0

        obj.obj("items")?.forEach { (id, elem) ->
            val one = elem as? JsonObject ?: return@forEach
            if (one["card"] !is JsonObject || id.isBlank() || '/' in id || '\\' in id || id.startsWith(".")) {
                return@forEach
            }
            val dir = File(charsRoot, id).apply { mkdirs() }
            for ((key, fileName) in CHAR_TEXT_FILES) {
                val content = one[key] ?: continue
                AtomicFileStore.writeTextAtomic(File(dir, fileName), JsonCodec.encode(content))
            }
            count++
        }

        val existingFolders = JsonCodec.parseArrayOrNull(AtomicFileStore.readTextOrNull(File(charsRoot, "folders.json")))
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
            .orEmpty()
        val incomingFolders = obj.stringList("folders").filter(String::isNotBlank)
        val mergedFolders = (existingFolders + incomingFolders).distinct()
        if (mergedFolders.isNotEmpty()) {
            AtomicFileStore.writeTextAtomic(
                File(charsRoot, "folders.json"),
                JsonCodec.encode(JsonArray(mergedFolders.map(::JsonPrimitive))),
            )
        }
        return count
    }

    private suspend fun exportReferences(): JsonObject {
        val refsDir = File(filesDir, "references")
        val rawItems = readJsonObjects(File(refsDir, "index.json"))
        val rawFolders = readJsonObjects(File(refsDir, "folders.json"))

        val nonImageItems = rawItems.filter { item ->
            item.string("kind").lowercase() != "image" &&
                item.string("ext").lowercase() !in IMAGE_EXTENSIONS
        }

        val filesMap = mutableMapOf<String, JsonElement>()
        for (item in nonImageItems) {
            val id = item.string("id")
            val ext = item.string("ext")
            if (id.isBlank() || ext.isBlank()) continue
            val f = File(refsDir, "$id.$ext")
            if (!f.isFile) continue
            if (ext.lowercase() in TEXT_EXTENSIONS) {
                val text = AtomicFileStore.readTextOrNull(f) ?: continue
                filesMap[id] = JsonPrimitive(text)
            } else {
                val bytes = f.readBytes()
                filesMap[id] = JsonPrimitive("b64:" + Base64.getEncoder().encodeToString(bytes))
            }
        }

        val sanitizedItems = nonImageItems.map { JsonObject(it - "personaImage") }
        return JsonObject(
            mapOf(
                "items" to JsonArray(sanitizedItems),
                "folders" to JsonArray(rawFolders),
                "files" to JsonObject(filesMap),
            ),
        )
    }

    /**
     * Merges incoming references without creating duplicate folders or duplicate items.
     */
    private suspend fun importReferencesDeduplicated(obj: JsonObject): Int {
        val refsDir = File(filesDir, "references").apply { mkdirs() }
        val existingFolders = readJsonObjects(File(refsDir, "folders.json")).toMutableList()
        val existingItems = readJsonObjects(File(refsDir, "index.json")).toMutableList()

        // Remap incoming folders by id OR normalized name so folders never duplicate
        val folderIdRemap = mutableMapOf<String, String>()
        val incomingFolders = obj.objList("folders")
        for (incoming in incomingFolders) {
            val inId = incoming.string("id").ifBlank { incoming.string("name") }
            val inName = incoming.string("name").ifBlank { inId }
            if (inId.isBlank()) continue

            val byId = existingFolders.firstOrNull { it.string("id") == inId }
            val byName = existingFolders.firstOrNull { normalize(it.string("name")) == normalize(inName) }
            val target = byId ?: byName
            if (target != null) {
                folderIdRemap[inId] = target.string("id").ifBlank { target.string("name") }
            } else {
                existingFolders.add(incoming)
                folderIdRemap[inId] = inId
            }
        }

        val filesObj = obj.obj("files") ?: JsonObject(emptyMap())
        var count = 0

        for (incomingRaw in obj.objList("items")) {
            val id = incomingRaw.string("id")
            if (id.isBlank() || '/' in id || '\\' in id || id.startsWith(".")) continue

            val origFolderId = incomingRaw.stringOrNull("folderId")?.takeIf(String::isNotBlank)
            val mappedFolderId = origFolderId?.let { folderIdRemap[it] ?: it }
            val incoming = if (mappedFolderId != origFolderId) {
                JsonObject(incomingRaw + ("folderId" to (mappedFolderId?.let(::JsonPrimitive) ?: JsonNull)))
            } else {
                incomingRaw
            }

            // Match by exact id first; if not found (global ref), match by (folderId, normalized name, kind)
            val isSession = !incoming.stringOrNull("sessionOf").isNullOrBlank()
            val matchIndex = existingItems.indexOfFirst { it.string("id") == id }.let { exactIdx ->
                if (exactIdx >= 0 || isSession) {
                    exactIdx
                } else {
                    existingItems.indexOfFirst { existing ->
                        existing.stringOrNull("sessionOf").isNullOrBlank() &&
                            existing.stringOrNull("folderId").orEmpty() == mappedFolderId.orEmpty() &&
                            normalize(existing.string("name")) == normalize(incoming.string("name")) &&
                            existing.string("kind").equals(incoming.string("kind"), ignoreCase = true)
                    }
                }
            }

            val targetId = if (matchIndex >= 0) existingItems[matchIndex].string("id") else id
            val ext = incoming.string("ext")
            if (ext.isNotBlank()) {
                val payload = (filesObj[id] as? JsonPrimitive)?.contentOrNull
                if (payload != null) {
                    val destFile = File(refsDir, "$targetId.$ext")
                    if (payload.startsWith("b64:")) {
                        AtomicFileStore.writeBytesAtomic(destFile, Base64.getDecoder().decode(payload.removePrefix("b64:")))
                    } else {
                        AtomicFileStore.writeTextAtomic(destFile, payload)
                    }
                }
            }

            val preservedPersonaImg = if (matchIndex >= 0) {
                existingItems[matchIndex].obj("personaImage")?.let { mapOf("personaImage" to it) }.orEmpty()
            } else {
                emptyMap()
            }
            val mergedItem = JsonObject(incoming + ("id" to JsonPrimitive(targetId)) + preservedPersonaImg)
            if (matchIndex >= 0) {
                existingItems[matchIndex] = mergedItem
            } else {
                existingItems.add(mergedItem)
            }
            count++
        }

        AtomicFileStore.writeTextAtomic(File(refsDir, "folders.json"), JsonCodec.encode(JsonArray(existingFolders)))
        AtomicFileStore.writeTextAtomic(File(refsDir, "index.json"), JsonCodec.encode(JsonArray(existingItems)))
        return count
    }

    private suspend fun readJsonArray(file: File): JsonArray {
        val raw = AtomicFileStore.readTextOrNull(file) ?: return JsonArray(emptyList())
        JsonCodec.parseArrayOrNull(raw)?.let { return it }
        val obj = JsonCodec.parseObjectOrNull(raw)
        return (obj?.get("items") as? JsonArray) ?: JsonArray(emptyList())
    }

    private suspend fun writeLibraryItems(file: File, items: List<JsonObject>) {
        AtomicFileStore.writeTextAtomic(file, JsonCodec.encode(JsonObject(mapOf("items" to JsonArray(items)))))
    }

    private suspend fun readJsonObjects(file: File): List<JsonObject> =
        readJsonArray(file).mapNotNull { it as? JsonObject }

    private fun normalize(text: String): String = text.trim().lowercase()

    companion object {
        private val CHAR_TEXT_FILES = listOf(
            "card" to "card.json",
            "meta" to "meta.json",
            "workshop" to "workshop.json",
            "imagegen" to "imagegen.json",
        )
        private val TEXT_EXTENSIONS = setOf("txt", "md", "json", "csv", "yaml", "yml", "html", "xml", "lua")
        private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")
    }
}
