package space.sgu.next.data.character

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import space.sgu.next.core.storage.AtomicFileStore
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.longOrNull
import space.sgu.next.core.storage.obj
import space.sgu.next.core.storage.string
import java.io.File

/**
 * Character storage repository compatible with legacy Nami next layout:
 * - files/characters/<id>/card.json
 * - files/characters/<id>/meta.json
 * - files/characters/<id>/icon.png
 * - files/characters/folders.json
 *
 * Strictly read-only during load/refresh: never modifies or overwrites existing files on startup.
 */
class CharacterRepository(
    private val rootDir: File,
) {
    private val _state = MutableStateFlow(CharacterLibraryState(loading = true))
    val state: StateFlow<CharacterLibraryState> = _state.asStateFlow()

    suspend fun refresh() {
        val loaded = withContext(Dispatchers.IO) {
            if (!rootDir.exists() || !rootDir.isDirectory) {
                return@withContext CharacterLibraryState(loading = false)
            }
            val dirs = rootDir.listFiles()
                ?.filter { it.isDirectory && File(it, "card.json").isFile }
                .orEmpty()

            val items = coroutineScope {
                dirs.map { dir ->
                    async(Dispatchers.IO) { runCatching { readSummary(dir) }.getOrNull() }
                }.awaitAll()
                    .filterNotNull()
                    .sortedByDescending { it.updatedAt }
            }

            val savedFolders = readFolders()
            val allFolders = (savedFolders + items.mapNotNull { it.folder }).distinct()

            CharacterLibraryState(
                loading = false,
                items = items,
                folders = allFolders,
            )
        }
        _state.value = loaded
    }

    fun characterDir(id: String): File = File(rootDir, id)

    private suspend fun readFolders(): List<String> {
        val raw = AtomicFileStore.readTextOrNull(File(rootDir, "folders.json")) ?: return emptyList()
        val array = JsonCodec.parseArrayOrNull(raw) ?: return emptyList()
        return array.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
    }

    private suspend fun readSummary(dir: File): CharacterSummary {
        val meta = JsonCodec.parseObjectOrNull(AtomicFileStore.readTextOrNull(File(dir, "meta.json")))
        val cardFile = File(dir, "card.json")
        val iconFile = File(dir, "icon.png").takeIf { it.isFile }

        val hasSummary = meta?.get("sum") != null
        val cardData: JsonObject? = if (hasSummary) {
            null
        } else {
            JsonCodec.parseObjectOrNull(AtomicFileStore.readTextOrNull(cardFile))?.obj("data")
        }

        val name = (if (hasSummary) meta.string("name") else cardData.string("name"))
            .trim()
            .ifEmpty { "이름 없는 캐릭터" }
        val creator = (if (hasSummary) meta.string("creator") else cardData.string("creator")).trim()
        val folder = meta.string("folder").trim().ifEmpty { null }
        val updatedAt = meta.longOrNull("updated") ?: cardFile.lastModified()
        val tagline = if (hasSummary) {
            meta.string("tagline")
        } else {
            extractTagline(cardData.string("description"))
        }

        return CharacterSummary(
            id = dir.name,
            name = name,
            creator = creator,
            folder = folder,
            updatedAt = updatedAt,
            tagline = tagline,
            iconFile = iconFile,
        )
    }

    private fun extractTagline(description: String): String =
        description.take(2000).replace(WHITESPACE, " ").trim().take(80)

    companion object {
        private val WHITESPACE = Regex("\\s+")
    }
}
