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
import space.sgu.next.core.storage.AtomicFileStore
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.boolean
import space.sgu.next.core.storage.objList
import space.sgu.next.core.storage.string
import space.sgu.next.core.storage.stringOrNull
import java.io.File

data class CharBlockDefaultsState(
    val girlBlocks: List<ImageTagBlock> = ImageGenNames.factoryDefaultBlocksFor(ImageGender.Girl),
    val boyBlocks: List<ImageTagBlock> = ImageGenNames.factoryDefaultBlocksFor(ImageGender.Boy),
    val girlCustomized: Boolean = false,
    val boyCustomized: Boolean = false,
) {
    fun blocksFor(gender: ImageGender): List<ImageTagBlock> =
        if (gender == ImageGender.Boy) boyBlocks else girlBlocks
}

/**
 * Manages user-customized default tag blocks per gender (`files/settings/char-block-defaults.json`).
 * Automatically hooks into [ImageGenNames.customDefaultsProvider] so newly created characters
 * and empty preset slots inherit the customized defaults.
 */
class CharBlockDefaultsRepository(
    private val file: File,
) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(CharBlockDefaultsState())
    val state: StateFlow<CharBlockDefaultsState> = _state.asStateFlow()

    init {
        ImageGenNames.customDefaultsProvider = { gender ->
            val s = _state.value
            when (gender) {
                ImageGender.Girl -> if (s.girlCustomized) s.girlBlocks else null
                ImageGender.Boy -> if (s.boyCustomized) s.boyBlocks else null
            }
        }
    }

    suspend fun refresh() {
        val loaded = mutex.withLock {
            withContext(Dispatchers.IO) {
                val raw = AtomicFileStore.readTextOrNull(file)
                parseState(JsonCodec.parseObjectOrNull(raw))
            }
        }
        _state.value = loaded
    }

    suspend fun saveGenderDefaults(gender: ImageGender, blocks: List<ImageTagBlock>) {
        mutex.withLock {
            val cur = _state.value
            val next = if (gender == ImageGender.Boy) {
                cur.copy(boyBlocks = blocks, boyCustomized = true)
            } else {
                cur.copy(girlBlocks = blocks, girlCustomized = true)
            }
            persist(next)
            _state.value = next
        }
    }

    suspend fun resetGenderDefaults(gender: ImageGender) {
        mutex.withLock {
            val cur = _state.value
            val factory = ImageGenNames.factoryDefaultBlocksFor(gender)
            val next = if (gender == ImageGender.Boy) {
                cur.copy(boyBlocks = factory, boyCustomized = false)
            } else {
                cur.copy(girlBlocks = factory, girlCustomized = false)
            }
            persist(next)
            _state.value = next
        }
    }

    private suspend fun persist(state: CharBlockDefaultsState) {
        val root = buildJsonObject {
            if (state.girlCustomized) put("girl", serializeBlocks(state.girlBlocks))
            if (state.boyCustomized) put("boy", serializeBlocks(state.boyBlocks))
        }
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            AtomicFileStore.writeTextAtomic(file, JsonCodec.encode(root))
        }
    }

    private fun parseState(root: JsonObject?): CharBlockDefaultsState {
        if (root == null) return CharBlockDefaultsState()
        val girlArr = root.objList("girl")
        val boyArr = root.objList("boy")
        return CharBlockDefaultsState(
            girlBlocks = if (girlArr.isNotEmpty()) girlArr.map(::parseBlock) else ImageGenNames.factoryDefaultBlocksFor(ImageGender.Girl),
            boyBlocks = if (boyArr.isNotEmpty()) boyArr.map(::parseBlock) else ImageGenNames.factoryDefaultBlocksFor(ImageGender.Boy),
            girlCustomized = girlArr.isNotEmpty(),
            boyCustomized = boyArr.isNotEmpty(),
        )
    }

    private fun parseBlock(o: JsonObject): ImageTagBlock = ImageTagBlock(
        name = o.string("name").ifBlank { "블록" },
        type = ImageBlockType.fromWire(o.stringOrNull("type")),
        text = o.string("text"),
        folder = o.stringOrNull("folder")?.takeIf(String::isNotBlank),
        enabled = if ("enabled" in o) o.boolean("enabled") else true,
    )

    companion object {
        fun serializeBlocks(blocks: List<ImageTagBlock>): JsonArray = JsonArray(
            blocks.map { b ->
                buildJsonObject {
                    put("name", b.name)
                    put("type", b.type.wireValue)
                    if (!b.isFolder && b.text.isNotBlank()) put("text", b.text)
                    b.folder?.takeIf(String::isNotBlank)?.let { put("folder", it) }
                    put("enabled", b.enabled)
                }
            },
        )
    }
}
