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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import space.sgu.next.core.storage.AtomicFileStore
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.boolean
import space.sgu.next.core.storage.longOrNull
import space.sgu.next.core.storage.objList
import space.sgu.next.core.storage.string
import space.sgu.next.core.storage.stringOrNull
import space.sgu.next.data.character.CardFields
import java.io.File

data class SavedImageCharacter(
    val id: String,
    val name: String,
    val gender: ImageGender,
    val blocks: List<ImageTagBlock>,
    val freePrompt: String = "",
    val freeNegative: String = "",
    val savedAt: Long = System.currentTimeMillis(),
)

/**
 * Persistent library of saved image characters (`files/settings/saved-image-characters.json`).
 * Stored in the app's persistent data directory (never cache) so characters can be reused
 * across projects via "캐릭터 추가" or "덮어쓰기".
 */
class SavedImageCharacterRepository(
    private val file: File,
) {
    private val mutex = Mutex()
    private val _items = MutableStateFlow<List<SavedImageCharacter>>(emptyList())
    val items: StateFlow<List<SavedImageCharacter>> = _items.asStateFlow()

    suspend fun refresh() {
        val loaded = mutex.withLock {
            withContext(Dispatchers.IO) {
                val raw = AtomicFileStore.readTextOrNull(file)
                parseList(JsonCodec.parseObjectOrNull(raw))
            }
        }
        _items.value = loaded
    }

    suspend fun saveCharacter(character: ImageCharacter): SavedImageCharacter {
        val entry = SavedImageCharacter(
            id = CardFields.shortId("sc"),
            name = character.name.ifBlank { "저장된 캐릭터" },
            gender = character.gender,
            blocks = character.blocks.map { it.copy() },
            freePrompt = character.freePrompt,
            freeNegative = character.freeNegative,
            savedAt = System.currentTimeMillis(),
        )
        mutex.withLock {
            val next = listOf(entry) + _items.value
            persist(next)
            _items.value = next
        }
        return entry
    }

    suspend fun deleteSaved(id: String) {
        mutex.withLock {
            val next = _items.value.filterNot { it.id == id }
            persist(next)
            _items.value = next
        }
    }

    private suspend fun persist(list: List<SavedImageCharacter>) {
        val root = buildJsonObject {
            put(
                "items",
                JsonArray(
                    list.map { item ->
                        buildJsonObject {
                            put("id", item.id)
                            put("name", item.name)
                            put("gender", item.gender.wireValue)
                            put("blocks", CharBlockDefaultsRepository.serializeBlocks(item.blocks))
                            if (item.freePrompt.isNotBlank()) put("freePrompt", item.freePrompt)
                            if (item.freeNegative.isNotBlank()) put("freeNegative", item.freeNegative)
                            put("savedAt", item.savedAt)
                        }
                    },
                ),
            )
        }
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            AtomicFileStore.writeTextAtomic(file, JsonCodec.encode(root))
        }
    }

    private fun parseList(root: JsonObject?): List<SavedImageCharacter> {
        if (root == null) return emptyList()
        return root.objList("items").map { o ->
            SavedImageCharacter(
                id = o.string("id").ifBlank { CardFields.shortId("sc") },
                name = o.string("name").ifBlank { "저장된 캐릭터" },
                gender = ImageGender.fromWire(o.stringOrNull("gender")),
                blocks = o.objList("blocks").map { bo ->
                    ImageTagBlock(
                        name = bo.string("name").ifBlank { "블록" },
                        type = ImageBlockType.fromWire(bo.stringOrNull("type")),
                        text = bo.string("text"),
                        folder = bo.stringOrNull("folder")?.takeIf(String::isNotBlank),
                        enabled = if ("enabled" in bo) bo.boolean("enabled") else true,
                    )
                },
                freePrompt = o.string("freePrompt"),
                freeNegative = o.string("freeNegative"),
                savedAt = o.longOrNull("savedAt") ?: 0L,
            )
        }
    }
}
