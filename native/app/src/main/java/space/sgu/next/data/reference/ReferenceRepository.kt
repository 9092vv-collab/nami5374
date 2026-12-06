package space.sgu.next.data.reference

import kotlinx.coroutines.Dispatchers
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
import space.sgu.next.core.storage.string
import space.sgu.next.core.storage.stringOrNull
import java.io.File

/**
 * Reference storage repository compatible with legacy Nami next layout:
 * - files/references/index.json
 * - files/references/folders.json
 *
 * Strictly read-only during refresh: never auto-seeds or overwrites user files.
 */
class ReferenceRepository(
    private val rootDir: File,
) {
    private val _state = MutableStateFlow(ReferenceLibraryState(loading = true))
    val state: StateFlow<ReferenceLibraryState> = _state.asStateFlow()

    suspend fun refresh() {
        val loaded = withContext(Dispatchers.IO) {
            if (!rootDir.exists() || !rootDir.isDirectory) {
                return@withContext ReferenceLibraryState(loading = false)
            }
            val folders = readFolders()
            val items = readItems()
            ReferenceLibraryState(
                loading = false,
                items = items,
                folders = folders,
            )
        }
        _state.value = loaded
    }

    private suspend fun readFolders(): List<ReferenceFolder> {
        val raw = AtomicFileStore.readTextOrNull(File(rootDir, "folders.json")) ?: return emptyList()
        val array = JsonCodec.parseArrayOrNull(raw) ?: return emptyList()
        return array.mapNotNull { elem ->
            when (elem) {
                is JsonObject -> {
                    val id = elem.string("id").ifBlank { elem.string("name") }
                    val name = elem.string("name").ifBlank { id }
                    if (id.isBlank()) null else ReferenceFolder(id = id, name = name)
                }
                is JsonPrimitive -> {
                    val name = elem.contentOrNull?.trim().orEmpty()
                    if (name.isBlank()) null else ReferenceFolder(id = name, name = name)
                }
                else -> null
            }
        }
    }

    private suspend fun readItems(): List<ReferenceItem> {
        val raw = AtomicFileStore.readTextOrNull(File(rootDir, "index.json")) ?: return emptyList()
        val array = JsonCodec.parseArrayOrNull(raw) ?: return emptyList()
        return array.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj.string("id")
            if (id.isBlank()) return@mapNotNull null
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
    }
}
