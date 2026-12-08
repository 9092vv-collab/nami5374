package space.sgu.next.data.character

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
import kotlinx.serialization.json.contentOrNull
import space.sgu.next.core.storage.AtomicFileStore
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.longOrNull
import space.sgu.next.core.storage.obj
import space.sgu.next.core.storage.string
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Character storage repository compatible with legacy Nami next layout:
 * - files/characters/<id>/card.json
 * - files/characters/<id>/meta.json
 * - files/characters/<id>/icon.png
 * - files/characters/<id>/x/ (unzipped CHARX assets)
 * - files/characters/folders.json
 *
 * Strictly read-only during refresh; every mutation writes atomically via [AtomicFileStore].
 */
class CharacterRepository(
    private val rootDir: File,
) {
    private val writeMutex = Mutex()
    private val cardCache = ConcurrentHashMap<String, JsonObject>()

    private val _state = MutableStateFlow(CharacterLibraryState(loading = true))
    val state: StateFlow<CharacterLibraryState> = _state.asStateFlow()

    /** Per-character revision map so editor screens reload only when their character changes. */
    private val _revisions = MutableStateFlow<Map<String, Int>>(emptyMap())
    val revisions: StateFlow<Map<String, Int>> = _revisions.asStateFlow()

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

    suspend fun readCard(id: String): JsonObject {
        cardCache[id]?.let { return it }
        val raw = AtomicFileStore.readTextOrNull(File(characterDir(id), "card.json"))
        val parsed = JsonCodec.parseObjectOrNull(raw)?.let(CardCodec::normalize)
        if (parsed != null) {
            cardCache[id] = parsed
            return parsed
        }
        return CardCodec.blankCard("", "")
    }

    suspend fun createCharacter(defaultCreator: String = "", folder: String? = null): String {
        val id = newCharacterId()
        writeMutex.withLock {
            val n = _state.value.items.count { it.name.startsWith("프로젝트") } + 1
            val card = CardCodec.blankCard(name = "프로젝트 $n", creator = defaultCreator.trim())
            val dir = characterDir(id).apply { mkdirs() }
            writeCardAndMetaLocked(id, dir, card, folder)
        }
        bumpRevision(id)
        refresh()
        return id
    }

    suspend fun duplicateCharacter(sourceId: String): String {
        val newId = newCharacterId()
        writeMutex.withLock {
            val srcDir = characterDir(sourceId)
            val dstDir = characterDir(newId)
            withContext(Dispatchers.IO) {
                srcDir.copyRecursively(dstDir, overwrite = true)
            }
            val srcCard = readCard(sourceId)
            val srcData = (srcCard["data"] as? JsonObject) ?: JsonObject(emptyMap())
            val newName = (CardCodec.getString(srcData, CardFields.NAME).ifBlank { "캐릭터" }) + " 사본"
            val updatedCard = JsonObject(srcCard + ("data" to CardCodec.setAt(srcData, CardFields.NAME, JsonPrimitive(newName))))
            val existingMeta = JsonCodec.parseObjectOrNull(AtomicFileStore.readTextOrNull(File(srcDir, "meta.json")))
            val folder = existingMeta.string("folder").trim().ifEmpty { null }
            writeCardAndMetaLocked(newId, dstDir, updatedCard, folder)
        }
        bumpRevision(newId)
        refresh()
        return newId
    }

    suspend fun deleteCharacter(id: String) {
        writeMutex.withLock {
            cardCache.remove(id)
            withContext(Dispatchers.IO) {
                characterDir(id).deleteRecursively()
            }
        }
        bumpRevision(id)
        refresh()
    }

    suspend fun updateCardData(id: String, transform: (JsonObject) -> JsonObject) {
        writeMutex.withLock {
            val card = readCard(id)
            val data = (card["data"] as? JsonObject) ?: JsonObject(emptyMap())
            val nextData = transform(data)
            if (nextData == data) return
            val nextCard = JsonObject(card + ("data" to nextData))
            val dir = characterDir(id).apply { mkdirs() }
            val meta = JsonCodec.parseObjectOrNull(AtomicFileStore.readTextOrNull(File(dir, "meta.json")))
            val folder = meta.string("folder").trim().ifEmpty { null }
            writeCardAndMetaLocked(id, dir, nextCard, folder)
        }
        bumpRevision(id)
        refresh()
    }

    suspend fun setIcon(id: String, sourceImageFile: File) {
        require(sourceImageFile.isFile) { "이미지 파일을 찾을 수 없어요." }
        writeMutex.withLock {
            val dir = characterDir(id)
            val bytes = withContext(Dispatchers.IO) { sourceImageFile.readBytes() }
            val target = File(dir, "icon.png")
            AtomicFileStore.writeBytesAtomic(target, bytes)
            runCatching { target.setLastModified(System.currentTimeMillis()) }
            val meta = JsonCodec.parseObjectOrNull(AtomicFileStore.readTextOrNull(File(dir, "meta.json")))
            val folder = meta.string("folder").trim().ifEmpty { null }
            val card = readCard(id)
            writeMetaLocked(dir, card, folder)
        }
        bumpRevision(id)
        refresh()
    }

    suspend fun addFolder(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        writeMutex.withLock {
            val current = readFolders()
            if (clean !in current) {
                writeFoldersLocked(current + clean)
            }
        }
        refresh()
    }

    suspend fun deleteFolder(name: String) {
        writeMutex.withLock {
            val current = readFolders().filter { it != name }
            writeFoldersLocked(current)
            // Move characters out of deleted folder (never delete the characters!)
            val affected = _state.value.items.filter { it.folder == name }
            for (c in affected) {
                val dir = characterDir(c.id)
                val card = readCard(c.id)
                writeMetaLocked(dir, card, folder = null)
            }
        }
        refresh()
    }

    suspend fun moveToFolder(id: String, folder: String?) {
        val cleanFolder = folder?.trim()?.ifEmpty { null }
        writeMutex.withLock {
            if (cleanFolder != null) {
                val current = readFolders()
                if (cleanFolder !in current) writeFoldersLocked(current + cleanFolder)
            }
            val dir = characterDir(id)
            if (!dir.isDirectory) return
            val card = readCard(id)
            writeMetaLocked(dir, card, folder = cleanFolder)
        }
        bumpRevision(id)
        refresh()
    }

    /** Imports a `.charx`, `.zip`, `.png`, or `.json` RisuAI card file safely. */
    suspend fun importCardFile(file: File): String {
        require(file.isFile) { "가져올 파일을 찾을 수 없어요." }
        val id = newCharacterId()
        writeMutex.withLock {
            val dir = characterDir(id).apply { mkdirs() }
            val bytes = withContext(Dispatchers.IO) { file.readBytes() }
            try {
                val card: JsonObject = when {
                    CardCodec.isZip(bytes) || file.extension.equals("charx", ignoreCase = true) -> {
                        val xDir = File(dir, "x")
                        val parsed = file.inputStream().use { CardCodec.unzipCharx(it, xDir) }
                        CardCodec.findMainIconInCharx(parsed, xDir)?.let { iconSrc ->
                            AtomicFileStore.writeBytesAtomic(File(dir, "icon.png"), iconSrc.readBytes())
                        }
                        parsed
                    }
                    CardCodec.isPng(bytes) -> {
                        val parsed = CardCodec.readPngCard(bytes)
                        AtomicFileStore.writeBytesAtomic(File(dir, "icon.png"), bytes)
                        parsed
                    }
                    else -> {
                        CardCodec.parseJson(String(bytes, Charsets.UTF_8))
                    }
                }
                writeCardAndMetaLocked(id, dir, card, folder = null)
            } catch (t: Throwable) {
                runCatching { dir.deleteRecursively() }
                throw t
            }
        }
        bumpRevision(id)
        refresh()
        return id
    }

    private suspend fun writeCardAndMetaLocked(id: String, dir: File, card: JsonObject, folder: String?) {
        cardCache[id] = card
        AtomicFileStore.writeTextAtomic(File(dir, "card.json"), JsonCodec.encode(card))
        writeMetaLocked(dir, card, folder)
    }

    private suspend fun writeMetaLocked(dir: File, card: JsonObject, folder: String?) {
        val data = card["data"] as? JsonObject
        val metaObj = buildJsonObject {
            if (folder != null) put("folder", JsonPrimitive(folder))
            put("updated", JsonPrimitive(System.currentTimeMillis()))
            put("sum", JsonPrimitive(1))
            put("name", JsonPrimitive(data.string("name")))
            put("creator", JsonPrimitive(data.string("creator")))
            put("tagline", JsonPrimitive(extractTagline(data.string("description"))))
        }
        AtomicFileStore.writeTextAtomic(File(dir, "meta.json"), JsonCodec.encode(metaObj))
    }

    private suspend fun writeFoldersLocked(folders: List<String>) {
        rootDir.mkdirs()
        AtomicFileStore.writeTextAtomic(
            File(rootDir, "folders.json"),
            JsonCodec.encode(JsonArray(folders.distinct().map(::JsonPrimitive))),
        )
    }

    private fun bumpRevision(id: String) {
        val cur = _revisions.value
        _revisions.value = cur + (id to ((cur[id] ?: 0) + 1))
    }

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

        val iconStamp = iconFile?.let { it.lastModified() * 31L + it.length() } ?: 0L
        return CharacterSummary(
            id = dir.name,
            name = name,
            creator = creator,
            folder = folder,
            updatedAt = updatedAt,
            tagline = tagline,
            iconFile = iconFile,
            iconStamp = iconStamp,
        )
    }

    private fun extractTagline(description: String): String =
        description.take(2000).replace(WHITESPACE, " ").trim().take(80)

    /** 새 세션 id: c + 3자리. 같은 폴더가 이미 있으면 다시 뽑음 (기존 세션의 긴 id는 그대로). */
    private fun newCharacterId(): String {
        while (true) {
            val id = CardFields.shortId("c")
            if (!characterDir(id).exists()) return id
        }
    }

    companion object {
        private val WHITESPACE = Regex("\\s+")
    }
}
