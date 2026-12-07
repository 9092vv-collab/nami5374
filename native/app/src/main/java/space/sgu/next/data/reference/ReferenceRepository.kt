package space.sgu.next.data.reference

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import space.sgu.next.core.storage.AtomicFileStore
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.longOrNull
import space.sgu.next.core.storage.string
import space.sgu.next.core.storage.stringOrNull
import java.io.File

/**
 * Reference storage repository compatible with legacy Nami next layout:
 * - files/references/index.json
 * - files/references/folders.json
 *
 * Strictly read-only during refresh: never auto-seeds or overwrites user files.
 * Temporary workshop session attachments (`sessionOf != null`) are excluded from the visible list.
 */
class ReferenceRepository(
    val rootDir: File,
) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(ReferenceLibraryState(loading = true))
    val state: StateFlow<ReferenceLibraryState> = _state.asStateFlow()

    suspend fun refresh() {
        val loaded = mutex.withLock {
            withContext(Dispatchers.IO) {
                if (!rootDir.exists() || !rootDir.isDirectory) {
                    return@withContext ReferenceLibraryState(loading = false)
                }
                val rawFolders = readRawObjects("folders.json")
                val rawItems = readRawObjects("index.json")

                val folders = parseFolders(rawFolders)
                val visibleItems = parseVisibleItems(rawItems)
                val duplicates = detectDuplicates(folders, visibleItems)

                ReferenceLibraryState(
                    loading = false,
                    items = visibleItems,
                    folders = folders,
                    duplicates = duplicates,
                )
            }
        }
        _state.value = loaded
    }

    /**
     * Explicitly removes duplicate folders (by normalized name) and duplicate global references
     * (by resolved folder + normalized name + kind), remapping folderIds safely and preserving
     * session-scoped items untouched.
     */
    suspend fun deduplicate(): DuplicateSummary {
        val removed = mutex.withLock {
            withContext(Dispatchers.IO) {
                if (!rootDir.exists() || !rootDir.isDirectory) return@withContext DuplicateSummary()

                val rawFolders = readRawObjects("folders.json")
                val rawItems = readRawObjects("index.json")

                // 1. Deduplicate folders by normalized name (keep first occurrence, remap rest)
                val folderByName = LinkedHashMap<String, JsonObject>()
                val folderIdRemap = mutableMapOf<String, String>()
                val keptFolders = mutableListOf<JsonObject>()
                var removedFolders = 0

                for (folder in rawFolders) {
                    val id = folder.string("id").ifBlank { folder.string("name") }
                    val name = folder.string("name").ifBlank { id }
                    val norm = normalizeKey(name)
                    if (id.isBlank()) continue
                    val existing = folderByName[norm]
                    if (existing == null) {
                        folderByName[norm] = folder
                        keptFolders.add(folder)
                        folderIdRemap[id] = id
                    } else {
                        val canonicalId = existing.string("id").ifBlank { existing.string("name") }
                        folderIdRemap[id] = canonicalId
                        removedFolders++
                    }
                }

                // 2. Deduplicate global items (sessionOf == null) by (canonicalFolderId, normalizedName, kind)
                // Keep the newest item (highest createdAt) or first if tied, and preserve session items untouched.
                val seenKeys = mutableMapOf<Triple<String, String, String>, Int>()
                val keptItems = mutableListOf<JsonObject>()
                var removedItems = 0

                for (item in rawItems) {
                    val sessionOf = item.stringOrNull("sessionOf")?.takeIf(String::isNotBlank)
                    if (sessionOf != null) {
                        keptItems.add(item)
                        continue
                    }

                    val oldFolderId = item.stringOrNull("folderId")?.takeIf(String::isNotBlank)
                    val mappedFolderId = oldFolderId?.let { folderIdRemap[it] ?: it }
                    val remappedItem = if (mappedFolderId != oldFolderId) {
                        JsonObject(item + ("folderId" to (mappedFolderId?.let(::JsonPrimitive) ?: JsonNull)))
                    } else {
                        item
                    }

                    val key = Triple(
                        mappedFolderId ?: "",
                        normalizeKey(remappedItem.string("name")),
                        remappedItem.string("kind").lowercase(),
                    )
                    val existingIndex = seenKeys[key]
                    if (existingIndex == null) {
                        seenKeys[key] = keptItems.size
                        keptItems.add(remappedItem)
                    } else {
                        val existing = keptItems[existingIndex]
                        val existingCreated = existing.longOrNull("createdAt") ?: 0L
                        val candidateCreated = remappedItem.longOrNull("createdAt") ?: 0L
                        // Prefer item that has an existing content file or newer timestamp
                        val existingHasFile = contentFile(existing).isFile
                        val candidateHasFile = contentFile(remappedItem).isFile
                        if ((!existingHasFile && candidateHasFile) || (existingHasFile == candidateHasFile && candidateCreated > existingCreated)) {
                            keptItems[existingIndex] = remappedItem
                        }
                        removedItems++
                    }
                }

                if (removedFolders > 0 || removedItems > 0) {
                    AtomicFileStore.writeTextAtomic(
                        File(rootDir, "folders.json"),
                        JsonCodec.encode(JsonArray(keptFolders)),
                    )
                    AtomicFileStore.writeTextAtomic(
                        File(rootDir, "index.json"),
                        JsonCodec.encode(JsonArray(keptItems)),
                    )
                }

                DuplicateSummary(
                    duplicateFolderCount = removedFolders,
                    duplicateItemCount = removedItems,
                )
            }
        }
        refresh()
        return removed
    }

    private fun contentFile(obj: JsonObject): File {
        val id = obj.string("id")
        val ext = obj.string("ext")
        return File(rootDir, "$id.$ext")
    }

    private suspend fun readRawObjects(fileName: String): List<JsonObject> {
        val raw = AtomicFileStore.readTextOrNull(File(rootDir, fileName)) ?: return emptyList()
        val array = JsonCodec.parseArrayOrNull(raw) ?: return emptyList()
        return array.mapNotNull { elem ->
            when (elem) {
                is JsonObject -> elem
                is JsonPrimitive -> elem.contentOrNull?.trim()?.takeIf(String::isNotBlank)?.let {
                    JsonObject(mapOf("id" to JsonPrimitive(it), "name" to JsonPrimitive(it)))
                }
                else -> null
            }
        }
    }

    private fun parseFolders(rawFolders: List<JsonObject>): List<ReferenceFolder> =
        rawFolders.mapNotNull { obj ->
            val id = obj.string("id").ifBlank { obj.string("name") }
            val name = obj.string("name").ifBlank { id }
            if (id.isBlank()) null else ReferenceFolder(id = id, name = name)
        }

    private fun parseVisibleItems(rawItems: List<JsonObject>): List<ReferenceItem> =
        rawItems.mapNotNull { obj ->
            val id = obj.string("id")
            if (id.isBlank()) return@mapNotNull null
            if (!obj.stringOrNull("sessionOf").isNullOrBlank()) return@mapNotNull null
            ReferenceItem(
                id = id,
                name = obj.string("name").ifBlank { "이름 없는 참고 자료" },
                kind = ReferenceKind.fromWire(obj.string("kind")),
                activation = ReferenceActivation.fromWire(obj.string("mode")),
                folderId = obj.stringOrNull("folderId")?.takeIf(String::isNotBlank),
                note = obj.string("note"),
                ext = obj.string("ext"),
                createdAt = obj.longOrNull("createdAt") ?: 0L,
            )
        }

    private fun detectDuplicates(
        folders: List<ReferenceFolder>,
        items: List<ReferenceItem>,
    ): DuplicateSummary {
        val folderNameById = folders.associate { it.id to normalizeKey(it.name) }
        val uniqueFolderNames = mutableSetOf<String>()
        var dupFolders = 0
        for (folder in folders) {
            if (!uniqueFolderNames.add(normalizeKey(folder.name))) dupFolders++
        }

        val uniqueItemKeys = mutableSetOf<Triple<String, String, ReferenceKind>>()
        var dupItems = 0
        for (item in items) {
            val folderKey = item.folderId?.let { folderNameById[it] ?: it } ?: ""
            val key = Triple(folderKey, normalizeKey(item.name), item.kind)
            if (!uniqueItemKeys.add(key)) dupItems++
        }

        return DuplicateSummary(
            duplicateFolderCount = dupFolders,
            duplicateItemCount = dupItems,
        )
    }

    suspend fun readTextContent(itemId: String): String = withContext(Dispatchers.IO) {
        if (!rootDir.exists() || !rootDir.isDirectory) return@withContext ""
        val rawItem = readRawObjects("index.json").firstOrNull { it.string("id") == itemId }
        val fileName = rawItem?.stringOrNull("file")?.takeIf(String::isNotBlank)
            ?: rawItem?.stringOrNull("ext")?.takeIf(String::isNotBlank)?.let { "$itemId.$it" }
            ?: "$itemId.txt"
        val candidate = File(rootDir, fileName)
        if (candidate.exists() && candidate.isFile) {
            return@withContext AtomicFileStore.readTextOrNull(candidate).orEmpty()
        }
        val fallback = File(rootDir, "$itemId.txt")
        if (fallback.exists() && fallback.isFile) {
            return@withContext AtomicFileStore.readTextOrNull(fallback).orEmpty()
        }
        rawItem?.stringOrNull("text") ?: rawItem?.stringOrNull("content") ?: ""
    }

    private fun normalizeKey(text: String): String = text.trim().lowercase()
}
