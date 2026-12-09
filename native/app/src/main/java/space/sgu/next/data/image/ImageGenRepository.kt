package space.sgu.next.data.image

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import space.sgu.next.core.storage.AtomicFileStore
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.boolean
import space.sgu.next.core.storage.longOrNull
import space.sgu.next.core.storage.obj
import space.sgu.next.core.storage.objList
import space.sgu.next.core.storage.string
import space.sgu.next.core.storage.stringList
import space.sgu.next.core.storage.stringOrNull
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import space.sgu.next.data.background.BackgroundWorkRepository
import space.sgu.next.data.character.CardFields
import space.sgu.next.data.style.ArtStyleRepository
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

enum class CompressFormatOption(val id: String, val label: String, val ext: String) {
    WEBP("webp", "WebP (추천)", "webp"),
    JPEG("jpg", "JPEG", "jpg"),
}

enum class CompressScope(val label: String) {
    UNCOMPRESSED("PNG만"),
    SELECTED("선별만"),
    ALL("전체"),
}

data class CompressResult(
    val converted: Int,
    val skipped: Int,
    val savedBytes: Long,
)

data class SelectedZipResult(
    val fileName: String,
    val bytes: ByteArray,
    val imageCount: Int,
)

/**
 * Per-character image generation repository (`files/characters/<id>/imagegen.json`).
 *
 * Guarantees:
 * - Atomic writes with unknown top-level JSON keys preserved.
 * - Backward compatible reading of legacy `imagegen.json` (folderId / legacy blockIds).
 * - Enforces all v2 rules: c+3 char IDs, name-based block/folder paths, empty preset slots on
 *   character deletion, same-gender slot replacement, and strict prohibition on AI deletions.
 */
class ImageGenRepository(
    private val charactersRoot: File,
    private val novelAiClient: NovelAiImageClient? = null,
    private val artStyleRepository: ArtStyleRepository? = null,
    private val backgroundWorkRepository: BackgroundWorkRepository? = null,
    private val scope: CoroutineScope? = null,
) {
    private val flows = ConcurrentHashMap<String, MutableStateFlow<ImageGenDocument>>()
    private val progressFlows = ConcurrentHashMap<String, MutableStateFlow<ImageGenProgress>>()
    private val activeGenJobs = ConcurrentHashMap<String, Job>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    private fun mutexFor(characterId: String): Mutex =
        locks.computeIfAbsent(characterId) { Mutex() }

    fun imageGenFile(characterId: String): File =
        File(File(charactersRoot, characterId), "imagegen.json")

    fun genDir(characterId: String): File =
        File(File(charactersRoot, characterId), "gen").apply { mkdirs() }

    fun imageFile(characterId: String, fileName: String): File =
        File(genDir(characterId), fileName)

    fun stateFor(characterId: String): StateFlow<ImageGenDocument> =
        flows.computeIfAbsent(characterId) { MutableStateFlow(ImageGenDocument()) }.asStateFlow()

    fun progressFor(characterId: String): StateFlow<ImageGenProgress> =
        progressFlows.computeIfAbsent(characterId) { MutableStateFlow(ImageGenProgress()) }.asStateFlow()

    private fun setProgress(characterId: String, progress: ImageGenProgress) {
        progressFlows.computeIfAbsent(characterId) { MutableStateFlow(progress) }.value = progress
    }

    fun cancelGeneration(characterId: String) {
        activeGenJobs.remove(characterId)?.cancel()
        setProgress(characterId, ImageGenProgress())
    }

    suspend fun load(characterId: String): ImageGenDocument = mutexFor(characterId).withLock {
        val file = imageGenFile(characterId)
        val raw = AtomicFileStore.readTextOrNull(file)
        val root = JsonCodec.parseObjectOrNull(raw) ?: JsonObject(emptyMap())
        val doc = parseDocument(root)
        flows.computeIfAbsent(characterId) { MutableStateFlow(doc) }.value = doc
        doc
    }

    suspend fun selectCharacter(characterId: String, imageCharId: String) {
        mutate(characterId) { doc ->
            doc.copy(selectedCharacterId = imageCharId)
        }
    }

    suspend fun addCharacter(characterId: String, name: String, gender: ImageGender): String {
        var createdId = ""
        mutate(characterId) { doc ->
            val created = ImageGenNames.newCharacter(
                name = name,
                gender = gender,
                takenIds = doc.characters.map { it.id },
            )
            createdId = created.id
            doc.copy(
                characters = doc.characters + created,
                selectedCharacterId = created.id,
            )
        }
        return createdId
    }

    suspend fun renameCharacter(characterId: String, imageCharId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        mutate(characterId) { doc ->
            doc.copy(
                characters = doc.characters.map { c ->
                    if (c.id == imageCharId) c.copy(name = clean) else c
                },
            )
        }
    }

    suspend fun togglePin(characterId: String, imageCharId: String) {
        mutate(characterId) { doc ->
            doc.copy(
                characters = doc.characters.map { c ->
                    if (c.id == imageCharId) c.copy(pinned = !c.pinned) else c
                },
            )
        }
    }

    /**
     * Deletes an image character (user-only action).
     * Any preset slot referencing this character is kept as an empty slot (`characterId = null`)
     * with its gender, blocks, prompt, and position preserved.
     */
    suspend fun deleteCharacter(characterId: String, imageCharId: String) {
        mutate(characterId) { doc ->
            val nextChars = doc.characters.filterNot { it.id == imageCharId }
            val nextPresets = doc.presets.map { p ->
                p.copy(
                    chars = p.chars.map { slot ->
                        if (slot.characterId == imageCharId) slot.copy(characterId = null) else slot
                    },
                )
            }
            val nextSelected = if (doc.selectedCharacterId == imageCharId) {
                nextChars.firstOrNull()?.id
            } else {
                doc.selectedCharacterId
            }
            doc.copy(
                characters = nextChars,
                selectedCharacterId = nextSelected,
                presets = nextPresets,
            )
        }
    }

    /**
     * Toggles a tag block or folder on a character:
     * - Only one folder can be active at a time (enabling a folder disables all other folders).
     * - Enabling a child block inside a folder activates its parent folder and disables other folders.
     * - Clothed top/bottom (`기본의상`, `폴더/상반신`, `폴더/하반신`, `폴더/상의`, `폴더/하의`) and undressed
     *   (`상반신(탈의)`, `하반신(탈의)`) cannot be active at the same time.
     */
    suspend fun toggleBlock(characterId: String, imageCharId: String, blockPath: String) {
        val target = ImageGenNames.normalizePath(blockPath)
        mutate(characterId) { doc ->
            doc.copy(
                characters = doc.characters.map { c ->
                    if (c.id != imageCharId) return@map c
                    val clicked = c.blocks.firstOrNull { it.normalizedPath == target } ?: return@map c
                    val turningOn = !clicked.enabled
                    val clickedFolderNorm = clicked.folder?.let(ImageGenNames::normalize)

                    val nextBlocks = c.blocks.map { b ->
                        if (b.normalizedPath == target) {
                            return@map b.copy(enabled = turningOn)
                        }
                        if (!turningOn) return@map b

                        var nextEnabled = b.enabled
                        // 1. Single active folder rule
                        if (clicked.isFolder && b.isFolder) {
                            nextEnabled = false
                        } else if (clickedFolderNorm != null && b.isFolder) {
                            nextEnabled = ImageGenNames.normalize(b.name) == clickedFolderNorm
                        }

                        // 2. Clothed <-> Undressed mutual exclusion (per body part: 상의 <-> 상반신(탈의), 하의 <-> 하반신(탈의))
                        val clickedIsBasicOutfitFolder = clicked.isFolder && ImageGenNames.normalize(clicked.name) == "기본의상"
                        if (clickedIsBasicOutfitFolder) {
                            val topActive = c.blocks.any { !it.isFolder && it.folder != null && ImageGenNames.normalize(it.folder) == "기본의상" && isClothedTop(it.path) && it.enabled }
                            val botActive = c.blocks.any { !it.isFolder && it.folder != null && ImageGenNames.normalize(it.folder) == "기본의상" && isClothedBottom(it.path) && it.enabled }
                            if (topActive && isUndressedTop(b.path)) nextEnabled = false
                            if (botActive && isUndressedBottom(b.path)) nextEnabled = false
                        }
                        if (isClothedTop(clicked.path) && isUndressedTop(b.path)) {
                            nextEnabled = false
                        }
                        if (isClothedBottom(clicked.path) && isUndressedBottom(b.path)) {
                            nextEnabled = false
                        }
                        if (isUndressedTop(clicked.path) && isClothedTop(b.path)) {
                            nextEnabled = false
                        }
                        if (isUndressedBottom(clicked.path) && isClothedBottom(b.path)) {
                            nextEnabled = false
                        }

                        if (nextEnabled != b.enabled) b.copy(enabled = nextEnabled) else b
                    }
                    c.copy(blocks = nextBlocks)
                },
            )
        }
    }

    /** Appends a new character from a saved character template after existing characters. */
    suspend fun addCharacterFromSaved(characterId: String, saved: SavedImageCharacter): String {
        var createdId = ""
        mutate(characterId) { doc ->
            val newId = CardFields.shortId("c", doc.characters.map { it.id })
            createdId = newId
            val created = ImageCharacter(
                id = newId,
                name = saved.name.ifBlank { "캐릭터 ${doc.characters.size + 1}" },
                gender = saved.gender,
                pinned = false,
                outfit = "기본의상",
                freePrompt = saved.freePrompt,
                freeNegative = saved.freeNegative,
                blocks = saved.blocks.map { it.copy() },
            )
            doc.copy(
                characters = doc.characters + created,
                selectedCharacterId = created.id,
            )
        }
        return createdId
    }

    /** Overwrites an existing character's tag blocks/folders completely with [saved] (ignoring existing tags). */
    suspend fun overwriteCharacterFromSaved(
        characterId: String,
        targetImageCharId: String,
        saved: SavedImageCharacter,
    ) {
        mutate(characterId) { doc ->
            doc.copy(
                characters = doc.characters.map { c ->
                    if (c.id != targetImageCharId) c
                    else c.copy(
                        gender = saved.gender,
                        blocks = saved.blocks.map { it.copy() },
                        freePrompt = saved.freePrompt.ifBlank { c.freePrompt },
                        freeNegative = saved.freeNegative.ifBlank { c.freeNegative },
                    )
                },
            )
        }
    }

    suspend fun addBlock(
        characterId: String,
        imageCharId: String,
        name: String,
        type: ImageBlockType,
        text: String = "",
        folderName: String? = null,
    ): String {
        var finalPath = ""
        mutate(characterId) { doc ->
            doc.copy(
                characters = doc.characters.map { c ->
                    if (c.id != imageCharId) return@map c
                    val targetFolder = if (type == ImageBlockType.Folder || folderName.isNullOrBlank()) {
                        null
                    } else {
                        c.blocks.firstOrNull {
                            it.isFolder && ImageGenNames.normalize(it.name) == ImageGenNames.normalize(folderName)
                        }?.name
                    }
                    val siblings = if (targetFolder == null) {
                        c.topLevelBlocks().map { it.name }
                    } else {
                        c.childrenOf(targetFolder).map { it.name }
                    }
                    val unique = ImageGenNames.uniqueName(name, siblings)
                    val newBlock = ImageTagBlock(
                        name = unique,
                        type = type,
                        text = if (type == ImageBlockType.Folder) "" else text,
                        folder = targetFolder,
                        enabled = true,
                    )
                    finalPath = newBlock.path
                    c.copy(blocks = c.blocks + newBlock)
                },
            )
        }
        return finalPath
    }

    /**
     * Updates a block or folder's name, type, text, or parent folder.
     * Automatically rewrites any matching block path references in presets and outfit when renamed/moved.
     */
    suspend fun updateBlock(
        characterId: String,
        imageCharId: String,
        oldPath: String,
        newName: String? = null,
        newType: ImageBlockType? = null,
        newText: String? = null,
        newFolder: String? = KEEP_FOLDER,
    ) {
        val targetNorm = ImageGenNames.normalizePath(oldPath)
        mutate(characterId) { doc ->
            val charObj = doc.characters.firstOrNull { it.id == imageCharId } ?: return@mutate doc
            val current = charObj.blocks.firstOrNull { it.normalizedPath == targetNorm } ?: return@mutate doc
            val locked = current.isLockedBase

            val resolvedFolder: String? = when {
                current.isFolder || locked -> current.folder
                newFolder == KEEP_FOLDER -> current.folder
                newFolder.isNullOrBlank() -> null
                else -> charObj.blocks.firstOrNull {
                    it.isFolder && ImageGenNames.normalize(it.name) == ImageGenNames.normalize(newFolder)
                }?.name
            }

            val resolvedType = when {
                current.isFolder || locked -> current.type
                newType == null || newType == ImageBlockType.Folder -> current.type
                else -> newType
            }

            val desiredName = if (locked || newName.isNullOrBlank()) current.name else newName.trim()
            val siblings = charObj.blocks
                .filter {
                    it.normalizedPath != current.normalizedPath &&
                        ImageGenNames.normalize(it.folder.orEmpty()) == ImageGenNames.normalize(resolvedFolder.orEmpty())
                }
                .map { it.name }

            val finalName = if (ImageGenNames.normalize(desiredName) == ImageGenNames.normalize(current.name) &&
                ImageGenNames.normalize(resolvedFolder.orEmpty()) == ImageGenNames.normalize(current.folder.orEmpty())
            ) {
                desiredName
            } else {
                ImageGenNames.uniqueName(desiredName, siblings)
            }

            val updated = current.copy(
                name = finalName,
                type = resolvedType,
                text = if (resolvedType == ImageBlockType.Folder) "" else (newText ?: current.text),
                folder = resolvedFolder,
            )

            // Build path rewrite map (also updates children if a folder was renamed)
            val rewrites = mutableMapOf<String, String>()
            if (current.path != updated.path) {
                rewrites[current.normalizedPath] = updated.path
            }

            val nextBlocks = charObj.blocks.map { b ->
                when {
                    b.normalizedPath == current.normalizedPath -> updated
                    current.isFolder && !b.folder.isNullOrBlank() &&
                        ImageGenNames.normalize(b.folder) == ImageGenNames.normalize(current.name) -> {
                        val moved = b.copy(folder = updated.name)
                        if (b.path != moved.path) rewrites[b.normalizedPath] = moved.path
                        moved
                    }
                    else -> b
                }
            }

            val nextOutfit = if (current.isFolder &&
                !charObj.outfit.isNullOrBlank() &&
                ImageGenNames.normalize(charObj.outfit) == ImageGenNames.normalize(current.name)
            ) {
                updated.name
            } else {
                charObj.outfit
            }

            val nextChars = doc.characters.map { c ->
                if (c.id == imageCharId) c.copy(outfit = nextOutfit, blocks = nextBlocks) else c
            }

            val nextPresets = if (rewrites.isEmpty()) {
                doc.presets
            } else {
                doc.presets.map { p ->
                    p.copy(
                        chars = p.chars.map { slot ->
                            if (slot.characterId != imageCharId) slot
                            else slot.copy(
                                blocks = slot.blocks.map { bp ->
                                    rewrites[ImageGenNames.normalizePath(bp)] ?: bp
                                },
                            )
                        },
                    )
                }
            }

            doc.copy(characters = nextChars, presets = nextPresets)
        }
    }

    /**
     * Deletes a non-locked block or folder (user-only action).
     * Deleting a folder promotes its child blocks to top-level (resolving name collisions with `(1)`).
     */
    suspend fun deleteBlock(characterId: String, imageCharId: String, blockPath: String) {
        val targetNorm = ImageGenNames.normalizePath(blockPath)
        mutate(characterId) { doc ->
            val charObj = doc.characters.firstOrNull { it.id == imageCharId } ?: return@mutate doc
            val target = charObj.blocks.firstOrNull { it.normalizedPath == targetNorm } ?: return@mutate doc
            if (target.isLockedBase) return@mutate doc

            val rewrites = mutableMapOf<String, String>()
            val remaining = charObj.blocks.filterNot { it.normalizedPath == targetNorm }
            val topNames = remaining.filter { it.folder.isNullOrBlank() }.map { it.name }.toMutableList()

            val nextBlocks = if (target.isFolder) {
                remaining.map { b ->
                    if (!b.folder.isNullOrBlank() && ImageGenNames.normalize(b.folder) == ImageGenNames.normalize(target.name)) {
                        val uniqueTop = ImageGenNames.uniqueName(b.name, topNames)
                        topNames.add(uniqueTop)
                        val promoted = b.copy(name = uniqueTop, folder = null)
                        rewrites[b.normalizedPath] = promoted.path
                        promoted
                    } else {
                        b
                    }
                }
            } else {
                remaining
            }

            val nextChars = doc.characters.map { c ->
                if (c.id == imageCharId) c.copy(blocks = nextBlocks) else c
            }
            val nextPresets = doc.presets.map { p ->
                p.copy(
                    chars = p.chars.map { slot ->
                        if (slot.characterId != imageCharId) slot
                        else slot.copy(
                            blocks = slot.blocks.mapNotNull { bp ->
                                val norm = ImageGenNames.normalizePath(bp)
                                if (norm == targetNorm) null else (rewrites[norm] ?: bp)
                            },
                        )
                    },
                )
            }
            doc.copy(characters = nextChars, presets = nextPresets)
        }
    }

    /**
     * Replaces the character in a preset slot with another character of the SAME gender,
     * preserving the slot's placed blocks, prompt, negative, and position intact.
     */
    suspend fun replacePresetSlotCharacter(
        characterId: String,
        presetId: String,
        slotId: String,
        newImageCharId: String?,
    ): Boolean {
        var replaced = false
        mutate(characterId) { doc ->
            val targetChar = newImageCharId?.let { id -> doc.characters.firstOrNull { it.id == id } }
            val nextPresets = doc.presets.map { p ->
                if (p.id != presetId) return@map p
                p.copy(
                    chars = p.chars.map { slot ->
                        if (slot.slotId != slotId) return@map slot
                        if (targetChar != null && targetChar.gender != slot.gender) {
                            return@map slot
                        }
                        replaced = true
                        slot.copy(characterId = targetChar?.id)
                    },
                )
            }
            doc.copy(presets = nextPresets)
        }
        return replaced
    }

    suspend fun addPreset(
        characterId: String,
        name: String,
        assetPrompt: String = "",
        chars: List<ImagePresetSlot> = emptyList(),
        note: String = "",
    ): String {
        var newId = ""
        mutate(characterId) { doc ->
            newId = ImageGenNames.newPresetId(doc.presets.map { it.id })
            val preset = ImagePreset(
                id = newId,
                name = name.trim().ifEmpty { "프리셋 ${doc.presets.size + 1}" },
                note = ImagePreset.sanitizeNote(note),
                assetPrompt = assetPrompt,
                chars = chars,
            )
            doc.copy(presets = doc.presets + preset)
        }
        return newId
    }

    /** Deletes a preset (user-only action). */
    suspend fun deletePreset(characterId: String, presetId: String) {
        deletePresets(characterId, setOf(presetId))
    }

    /** Deletes only generated images for the selected presets while keeping preset configs intact. */
    suspend fun deletePresetImagesOnly(characterId: String, presetIds: Set<String>) {
        if (presetIds.isEmpty()) return
        val filesToDelete = mutableListOf<String>()
        mutate(characterId) { doc ->
            doc.copy(
                presets = doc.presets.map { p ->
                    if (p.id !in presetIds) p
                    else {
                        p.images.forEach { filesToDelete.add(it.file) }
                        p.copy(images = emptyList())
                    }
                },
            )
        }
        withContext(Dispatchers.IO) {
            filesToDelete.forEach { runCatching { imageFile(characterId, it).delete() } }
        }
    }

    /** Deletes selected presets AND their generated image files (user-only action). */
    suspend fun deletePresets(characterId: String, presetIds: Set<String>) {
        if (presetIds.isEmpty()) return
        val filesToDelete = mutableListOf<String>()
        mutate(characterId) { doc ->
            doc.presets.filter { it.id in presetIds }.forEach { p ->
                p.images.forEach { filesToDelete.add(it.file) }
            }
            doc.copy(presets = doc.presets.filterNot { it.id in presetIds })
        }
        withContext(Dispatchers.IO) {
            filesToDelete.forEach { runCatching { imageFile(characterId, it).delete() } }
        }
    }

    suspend fun updateFreePrompt(
        characterId: String,
        imageCharId: String,
        freePrompt: String? = null,
        freeNegative: String? = null,
    ) {
        mutate(characterId) { doc ->
            doc.copy(
                characters = doc.characters.map { c ->
                    if (c.id != imageCharId) c
                    else c.copy(
                        freePrompt = freePrompt ?: c.freePrompt,
                        freeNegative = freeNegative ?: c.freeNegative,
                    )
                },
            )
        }
    }

    suspend fun registerPreviewAsIcon(characterId: String): Boolean {
        val doc = load(characterId)
        val preview = doc.previewImage?.takeIf(String::isNotBlank) ?: return false
        if (!imageFile(characterId, preview).exists()) return false
        mutate(characterId) { cur ->
            val nextGallery = if (preview in cur.iconGallery) cur.iconGallery else listOf(preview) + cur.iconGallery
            cur.copy(iconGallery = nextGallery)
        }
        return true
    }

    suspend fun removeIconFromGallery(characterId: String, fileName: String) {
        mutate(characterId) { cur ->
            cur.copy(iconGallery = cur.iconGallery.filterNot { it == fileName })
        }
    }

    suspend fun toggleSeedFixed(characterId: String) {
        mutate(characterId) { cur -> cur.copy(seedFixed = !cur.seedFixed) }
    }

    suspend fun updatePresetMeta(
        characterId: String,
        presetId: String,
        name: String? = null,
        imageType: String? = null,
        note: String? = null,
        size: ImageSizeSpec? = null,
        assetPrompt: String? = null,
        assetNegative: String? = null,
    ) {
        mutate(characterId) { doc ->
            doc.copy(
                presets = doc.presets.map { p ->
                    if (p.id != presetId) p
                    else p.copy(
                        name = name?.trim()?.takeIf(String::isNotEmpty) ?: p.name,
                        imageType = imageType ?: p.imageType,
                        note = note?.let(ImagePreset::sanitizeNote) ?: p.note,
                        size = size ?: p.size,
                        assetPrompt = assetPrompt ?: p.assetPrompt,
                        assetNegative = assetNegative ?: p.assetNegative,
                    )
                },
            )
        }
    }

    suspend fun addPresetSlot(characterId: String, presetId: String, imageCharId: String) {
        mutate(characterId) { doc ->
            val targetChar = doc.characters.firstOrNull { it.id == imageCharId } ?: return@mutate doc
            val takenSlots = doc.presets.flatMap { it.chars }.map { it.slotId }
            val defaultBlocks = targetChar.blocks
                .filter { !it.isFolder && !it.isNegative && it.enabled }
                .filterNot { isUndressedTop(it.path) || isUndressedBottom(it.path) || ImageGenNames.normalize(it.name) == "보지" }
                .map { it.path }

            doc.copy(
                presets = doc.presets.map { p ->
                    if (p.id != presetId) return@map p
                    val useCustom = p.chars.any { it.pos.mode == "custom" }
                    val pos = if (useCustom) firstFreeGridCell(p.chars) else ImageSlotPos()
                    val slot = ImagePresetSlot(
                        slotId = ImageGenNames.newSlotId(takenSlots),
                        gender = targetChar.gender,
                        characterId = targetChar.id,
                        blocks = defaultBlocks,
                        pos = pos,
                    )
                    p.copy(chars = p.chars + slot)
                },
            )
        }
    }

    suspend fun removePresetSlot(characterId: String, presetId: String, slotId: String) {
        mutate(characterId) { doc ->
            doc.copy(
                presets = doc.presets.map { p ->
                    if (p.id != presetId) p else p.copy(chars = p.chars.filterNot { it.slotId == slotId })
                },
            )
        }
    }

    /**
     * Toggles a block on a preset slot while enforcing priority & mutual exclusion:
     * - Clothed top (`상반신`, dynamically resolved from the character's active outfit folder's `상의`)
     *   <-> `상반신(탈의)` cannot coexist.
     * - Clothed bottom (`하반신`, dynamically resolved from the character's active outfit folder's `하의`)
     *   <-> `하반신(탈의)` cannot coexist.
     */
    suspend fun togglePresetSlotBlock(
        characterId: String,
        presetId: String,
        slotId: String,
        blockPath: String,
    ) {
        val normTarget = ImageGenNames.normalizePath(blockPath)
        val targetIsTop = isClothedTop(blockPath)
        val targetIsBot = isClothedBottom(blockPath)
        mutate(characterId) { doc ->
            doc.copy(
                presets = doc.presets.map { p ->
                    if (p.id != presetId) return@map p
                    p.copy(
                        chars = p.chars.map { slot ->
                            if (slot.slotId != slotId) return@map slot
                            val exists = when {
                                targetIsTop -> slot.blocks.any { isClothedTop(it) }
                                targetIsBot -> slot.blocks.any { isClothedBottom(it) }
                                else -> slot.blocks.any { ImageGenNames.normalizePath(it) == normTarget }
                            }
                            val nextBlocks = if (exists) {
                                when {
                                    targetIsTop -> slot.blocks.filterNot { isClothedTop(it) }
                                    targetIsBot -> slot.blocks.filterNot { isClothedBottom(it) }
                                    else -> slot.blocks.filterNot { ImageGenNames.normalizePath(it) == normTarget }
                                }
                            } else {
                                val filtered = slot.blocks.filterNot { existing ->
                                    (targetIsTop && (isUndressedTop(existing) || isClothedTop(existing))) ||
                                        (isUndressedTop(blockPath) && isClothedTop(existing)) ||
                                        (targetIsBot && (isUndressedBottom(existing) || isClothedBottom(existing))) ||
                                        (isUndressedBottom(blockPath) && isClothedBottom(existing))
                                }
                                val canonical = when {
                                    targetIsTop -> "상반신"
                                    targetIsBot -> "하반신"
                                    else -> blockPath
                                }
                                filtered + canonical
                            }
                            slot.copy(blocks = nextBlocks)
                        },
                    )
                },
            )
        }
    }

    /**
     * Sets position mode/coordinates for a slot.
     * Enforces NovelAI rule: if one slot is `custom`, all slots in the preset become `custom`
     * (with unique grid cells); if `auto`, all slots become `auto`.
     */
    suspend fun setPresetSlotPos(
        characterId: String,
        presetId: String,
        slotId: String,
        mode: String,
        col: Int = 2,
        row: Int = 2,
    ) {
        mutate(characterId) { doc ->
            doc.copy(
                presets = doc.presets.map { p ->
                    if (p.id != presetId) return@map p
                    val updatedChars = if (mode == "auto") {
                        p.chars.map { it.copy(pos = ImageSlotPos("auto", 0, 0)) }
                    } else {
                        val occupied = mutableSetOf<Pair<Int, Int>>()
                        val targetCell = col.coerceIn(0, 4) to row.coerceIn(0, 4)
                        occupied.add(targetCell)
                        p.chars.map { slot ->
                            if (slot.slotId == slotId) {
                                slot.copy(pos = ImageSlotPos("custom", targetCell.first, targetCell.second))
                            } else {
                                val curCell = slot.pos.col.coerceIn(0, 4) to slot.pos.row.coerceIn(0, 4)
                                val assigned = if (slot.pos.mode == "custom" && curCell !in occupied) {
                                    curCell
                                } else {
                                    findFirstFreeCell(occupied)
                                }
                                occupied.add(assigned)
                                slot.copy(pos = ImageSlotPos("custom", assigned.first, assigned.second))
                            }
                        }
                    }
                    p.copy(chars = updatedChars)
                },
            )
        }
    }

    suspend fun updatePresetSlotPrompt(
        characterId: String,
        presetId: String,
        slotId: String,
        prompt: String? = null,
        negative: String? = null,
    ) {
        mutate(characterId) { doc ->
            doc.copy(
                presets = doc.presets.map { p ->
                    if (p.id != presetId) return@map p
                    p.copy(
                        chars = p.chars.map { s ->
                            if (s.slotId != slotId) s
                            else s.copy(
                                prompt = prompt ?: s.prompt,
                                negative = negative ?: s.negative,
                            )
                        },
                    )
                },
            )
        }
    }

    suspend fun togglePresetImageSelected(characterId: String, presetId: String, imageId: String) {
        mutate(characterId) { doc ->
            doc.copy(
                presets = doc.presets.map { p ->
                    if (p.id != presetId) p
                    else p.copy(
                        images = p.images.map { im ->
                            if (im.id == imageId) im.copy(selected = !im.selected) else im
                        },
                    )
                },
            )
        }
    }

    suspend fun applyImageSelections(characterId: String, selectedByImageId: Map<String, Boolean>) {
        if (selectedByImageId.isEmpty()) return
        mutate(characterId) { doc ->
            doc.copy(
                presets = doc.presets.map { p ->
                    val changed = p.images.any { im ->
                        val next = selectedByImageId[im.id]
                        next != null && next != im.selected
                    }
                    if (!changed) p
                    else p.copy(
                        images = p.images.map { im ->
                            val next = selectedByImageId[im.id]
                            if (next != null && next != im.selected) im.copy(selected = next) else im
                        },
                    )
                },
            )
        }
    }

    fun countCompressTargets(doc: ImageGenDocument, scope: CompressScope): Int =
        doc.presets.sumOf { p -> p.images.count { im -> matchesCompressScope(im, scope) } }

    private fun matchesCompressScope(img: ImagePresetImage, scope: CompressScope): Boolean =
        when (scope) {
            CompressScope.ALL -> true
            CompressScope.SELECTED -> img.selected
            CompressScope.UNCOMPRESSED -> {
                val ext = img.file.substringAfterLast('.', "").lowercase()
                ext != "webp" && ext != "jpg" && ext != "jpeg"
            }
        }

    @Suppress("DEPRECATION")
    suspend fun compressPresetImages(
        characterId: String,
        format: CompressFormatOption,
        quality: Int,
        scope: CompressScope,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): CompressResult = withContext(Dispatchers.IO) {
        val doc = stateFor(characterId).value
        val q = quality.coerceIn(5, 100)
        val targets = doc.presets.flatMap { p ->
            p.images.filter { matchesCompressScope(it, scope) }.map { p.id to it }
        }
        val total = targets.size
        onProgress(0, total)
        if (total == 0) return@withContext CompressResult(converted = 0, skipped = 0, savedBytes = 0L)

        val compressFmt = when (format) {
            CompressFormatOption.WEBP -> Bitmap.CompressFormat.WEBP
            CompressFormatOption.JPEG -> Bitmap.CompressFormat.JPEG
        }
        val replacedByImageId = mutableMapOf<String, String>()
        val filesToDelete = mutableListOf<File>()
        var done = 0
        var converted = 0
        var skipped = 0
        var savedBytes = 0L

        for ((_, img) in targets) {
            val srcFile = imageFile(characterId, img.file)
            if (!srcFile.isFile) {
                skipped++
                onProgress(++done, total)
                continue
            }
            val origBytes = srcFile.length()
            val srcExt = srcFile.extension.lowercase()
            val bmp = runCatching { BitmapFactory.decodeFile(srcFile.absolutePath) }.getOrNull()
            if (bmp == null) {
                skipped++
                onProgress(++done, total)
                continue
            }
            val encoded = try {
                val baos = ByteArrayOutputStream()
                val ok = bmp.compress(compressFmt, q, baos)
                if (ok) baos.toByteArray() else null
            } finally {
                bmp.recycle()
            }
            if (encoded == null || encoded.isEmpty()) {
                skipped++
                onProgress(++done, total)
                continue
            }
            val smaller = encoded.size.toLong() < origBytes
            val extChanged = srcExt != format.ext
            if (smaller || extChanged) {
                val baseName = img.file.substringBeforeLast('.')
                val newFileName = "$baseName.${format.ext}"
                val dstFile = imageFile(characterId, newFileName)
                AtomicFileStore.writeBytesAtomic(dstFile, encoded)
                if (newFileName != img.file) {
                    filesToDelete.add(srcFile)
                }
                replacedByImageId[img.id] = newFileName
                savedBytes += (origBytes - encoded.size.toLong())
                converted++
            } else {
                skipped++
            }
            onProgress(++done, total)
        }

        if (replacedByImageId.isNotEmpty()) {
            mutate(characterId) { cur ->
                cur.copy(
                    presets = cur.presets.map { p ->
                        val hasUpdate = p.images.any { it.id in replacedByImageId }
                        if (!hasUpdate) p
                        else p.copy(
                            images = p.images.map { im ->
                                val nextFile = replacedByImageId[im.id]
                                if (nextFile != null) im.copy(file = nextFile) else im
                            },
                        )
                    },
                )
            }
            for (oldFile in filesToDelete) {
                runCatching { oldFile.delete() }
            }
        }

        CompressResult(converted = converted, skipped = skipped, savedBytes = savedBytes)
    }

    suspend fun exportSelectedZip(
        characterId: String,
        doc: ImageGenDocument,
    ): SelectedZipResult = withContext(Dispatchers.IO) {
        val baos = ByteArrayOutputStream()
        val usedNames = mutableSetOf<String>()
        var count = 0
        ZipOutputStream(baos).use { zos ->
            for (preset in doc.presets) {
                val picked = preset.images.filter { it.selected }
                if (picked.isEmpty()) continue
                val baseRaw = preset.imageName.trim().ifBlank { preset.name.trim() }.ifBlank { "image" }
                val baseSafe = baseRaw.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").trim('_').ifBlank { "image" }
                picked.forEachIndexed { idx, img ->
                    val file = imageFile(characterId, img.file)
                    if (!file.isFile) return@forEachIndexed
                    val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@forEachIndexed
                    val ext = file.extension.lowercase().ifBlank { "png" }
                    val stem = if (picked.size == 1) baseSafe else "${baseSafe}_${idx + 1}"
                    var entryName = "$stem.$ext"
                    var dup = 2
                    while (!usedNames.add(entryName.lowercase())) {
                        entryName = "${stem}_${dup}.$ext"
                        dup++
                    }
                    val entry = ZipEntry(entryName).apply {
                        method = ZipEntry.STORED
                        size = bytes.size.toLong()
                        compressedSize = bytes.size.toLong()
                        crc = CRC32().apply { update(bytes) }.value
                    }
                    zos.putNextEntry(entry)
                    zos.write(bytes)
                    zos.closeEntry()
                    count++
                }
            }
        }
        val zipStem = (doc.templateName?.trim()?.ifBlank { null } ?: "selected_images")
            .replace(Regex("[\\\\/:*?\"<>|]+"), "_")
            .trim()
            .ifBlank { "selected_images" }
        SelectedZipResult(
            fileName = "${zipStem}_selected.zip",
            bytes = baos.toByteArray(),
            imageCount = count,
        )
    }

    suspend fun deletePresetImage(characterId: String, presetId: String, imageId: String) {
        var fileToDelete: String? = null
        mutate(characterId) { doc ->
            doc.copy(
                presets = doc.presets.map { p ->
                    if (p.id != presetId) p
                    else {
                        fileToDelete = p.images.firstOrNull { it.id == imageId }?.file
                        p.copy(images = p.images.filterNot { it.id == imageId })
                    }
                },
            )
        }
        fileToDelete?.let { f ->
            withContext(Dispatchers.IO) { runCatching { imageFile(characterId, f).delete() } }
        }
    }

    /**
     * Switches the active preset template for this character project.
     * - The currently active template's session (characters, tag blocks, presets, generated images)
     *   is automatically snapshotted into [ImageGenDocument.templateSessions] so switching never wipes work.
     * - Each template session is strictly isolated: switching to another template restores THAT template's
     *   own saved session (if visited before) or initializes a fresh session from [template.data].
     */
    suspend fun applyTemplate(characterId: String, template: SavedImageTemplate) {
        mutate(characterId) { doc ->
            if (doc.templateId == template.id) return@mutate doc

            val updatedSessions = doc.templateSessions.toMutableMap()
            if (doc.templateId != null || doc.characters.isNotEmpty() || doc.presets.isNotEmpty()) {
                val prevKey = doc.templateId?.takeIf(String::isNotBlank) ?: "__default__"
                updatedSessions[prevKey] = TemplateSessionSnapshot(
                    templateId = prevKey,
                    templateName = doc.templateName?.takeIf(String::isNotBlank) ?: "기본",
                    characters = doc.characters,
                    selectedCharacterId = doc.selectedCharacterId,
                    presets = doc.presets,
                )
            }

            val existingSession = updatedSessions[template.id]
            if (existingSession != null) {
                return@mutate doc.copy(
                    characters = existingSession.characters,
                    selectedCharacterId = existingSession.selectedCharacterId ?: existingSession.characters.firstOrNull()?.id,
                    presets = existingSession.presets,
                    templateId = template.id,
                    templateName = template.name,
                    templateSessions = updatedSessions,
                )
            }

            val tplData = template.data
            val tplChars = tplData.objList("characters")
            val tplCharById = tplChars.associateBy { it.string("id") }

            val blockPathById = mutableMapOf<String, String>()
            val tplCharGender = mutableMapOf<String, ImageGender>()
            val newCharIdByTplId = mutableMapOf<String, String>()
            val takenCharIds = mutableListOf<String>()

            val templateCharacters: List<ImageCharacter> = tplChars.mapIndexed { idx, tc ->
                val tcid = tc.string("id")
                val tBlocks = tc.objList("blocks")
                val folderNameById = mutableMapOf<String, String>()
                tBlocks.forEach { b ->
                    if (ImageBlockType.fromWire(b.stringOrNull("type")) == ImageBlockType.Folder) {
                        folderNameById[b.string("id")] = b.string("name")
                    }
                }
                var detectedGender = ImageGender.Girl
                val parsedBlocks = mutableListOf<ImageTagBlock>()
                for (b in tBlocks) {
                    val bid = b.string("id")
                    val bname = b.string("name").ifBlank { "블록" }
                    val btype = ImageBlockType.fromWire(b.stringOrNull("type"))
                    val fname = b.stringOrNull("folderId")?.let { folderNameById[it] } ?: b.stringOrNull("folder")?.takeIf(String::isNotBlank)
                    val path = if (fname.isNullOrBlank()) bname else "$fname/$bname"
                    if (bid.isNotBlank()) blockPathById[bid] = path
                    val norm = ImageGenNames.normalize(bname)
                    if (norm.startsWith("성별") && ("남" in norm || b.string("text").contains("boy", ignoreCase = true))) {
                        detectedGender = ImageGender.Boy
                    }
                    parsedBlocks.add(
                        ImageTagBlock(
                            name = bname,
                            type = btype,
                            text = if (btype == ImageBlockType.Folder) "" else b.string("text"),
                            folder = if (btype == ImageBlockType.Folder) null else fname,
                            enabled = if ("enabled" in b) b.boolean("enabled") else true,
                            legacyId = bid.takeIf(String::isNotBlank),
                        ),
                    )
                }
                val gender = tc.stringOrNull("gender")?.let(ImageGender::fromWire) ?: detectedGender
                tplCharGender[tcid] = gender

                val newId = CardFields.shortId("c", takenCharIds).also { takenCharIds.add(it) }
                if (tcid.isNotBlank()) newCharIdByTplId[tcid] = newId

                val hasBasicOutfitFolder = parsedBlocks.any { it.isFolder && ImageGenNames.normalize(it.name) == "기본의상" }
                val cleanedBlocks = if (hasBasicOutfitFolder) {
                    val topLegacyText = parsedBlocks.firstOrNull { !it.isFolder && it.folder.isNullOrBlank() && ImageGenNames.normalize(it.name) == "상반신" }?.text.orEmpty()
                    val botLegacyText = parsedBlocks.firstOrNull { !it.isFolder && it.folder.isNullOrBlank() && ImageGenNames.normalize(it.name) == "하반신" }?.text.orEmpty()
                    parsedBlocks
                        .filterNot { !it.isFolder && it.folder.isNullOrBlank() && (ImageGenNames.normalize(it.name) == "상반신" || ImageGenNames.normalize(it.name) == "하반신") }
                        .map { b ->
                            when {
                                b.folder != null && ImageGenNames.normalize(b.folder) == "기본의상" && ImageGenNames.normalize(b.name) == "상의" && b.text.isBlank() && topLegacyText.isNotBlank() ->
                                    b.copy(text = topLegacyText)
                                b.folder != null && ImageGenNames.normalize(b.folder) == "기본의상" && ImageGenNames.normalize(b.name) == "하의" && b.text.isBlank() && botLegacyText.isNotBlank() ->
                                    b.copy(text = botLegacyText)
                                else -> b
                            }
                        }
                } else {
                    parsedBlocks
                }

                val finalBlocks = if (cleanedBlocks.isNotEmpty()) cleanedBlocks else ImageGenNames.defaultBlocksFor(gender)
                ImageCharacter(
                    id = newId,
                    name = tc.string("name").ifBlank { if (gender == ImageGender.Girl) "캐릭터 ${idx + 1}" else "남자" },
                    gender = gender,
                    pinned = false,
                    outfit = tc.stringOrNull("outfit") ?: "기본의상",
                    size = tc.obj("size")?.let(::parseSize),
                    freePrompt = "",
                    freeNegative = "",
                    blocks = finalBlocks,
                )
            }

            val takenPresetIds = mutableSetOf<String>()
            val takenSlotIds = mutableSetOf<String>()

            val newPresets = tplData.objList("presets").map { po ->
                val pid = ImageGenNames.newPresetId(takenPresetIds).also { takenPresetIds.add(it) }
                val slots = po.objList("chars").map { so ->
                    val tcid = so.string("characterId")
                    val g = so.stringOrNull("gender")?.let(ImageGender::fromWire)
                        ?: tplCharGender[tcid]
                        ?: ImageGender.Girl
                    val assignedId = newCharIdByTplId[tcid]
                    val rawRefs = so.stringList("blocks").ifEmpty { so.stringList("blockIds") }
                    val resolvedBlocks = rawRefs.mapNotNull { ref ->
                        val rawPath = blockPathById[ref] ?: ref
                        if (tplCharById[tcid]?.objList("blocks")?.any { it.string("id") == ref && it.string("type") == "folder" } == true) {
                            null
                        } else {
                            when {
                                isClothedTop(rawPath) -> "상반신"
                                isClothedBottom(rawPath) -> "하반신"
                                else -> rawPath
                            }
                        }
                    }.distinct()
                    ImagePresetSlot(
                        slotId = ImageGenNames.newSlotId(takenSlotIds).also { takenSlotIds.add(it) },
                        gender = g,
                        characterId = assignedId,
                        blocks = resolvedBlocks,
                        prompt = so.string("prompt"),
                        negative = so.string("negative"),
                        pos = parsePosElement(so["pos"]),
                    )
                }
                ImagePreset(
                    id = pid,
                    name = po.string("name").ifBlank { "프리셋" },
                    imageName = po.string("imageName").ifBlank { po.string("name") },
                    imageType = po.string("imageType").ifBlank { "asset" },
                    note = ImagePreset.sanitizeNote(po.string("note")),
                    size = po.obj("size")?.let(::parseSize),
                    assetPrompt = po.string("assetPrompt"),
                    assetNegative = po.string("assetNegative"),
                    chars = slots,
                )
            }

            doc.copy(
                characters = templateCharacters,
                selectedCharacterId = templateCharacters.firstOrNull()?.id,
                presets = newPresets,
                templateId = template.id,
                templateName = template.name,
                templateSessions = updatedSessions,
            )
        }
    }

    /**
     * Exports the currently open preset template payload:
     * - Presets (poses/actions/slots/block paths) are preserved in full.
     * - Characters export ONLY their tag-block STRUCTURE (names, folders, types, enabled flags);
     *   character-specific inner tag texts, character names, and free prompts are stripped so
     *   saving a theme template (e.g. 무협/판타지/SF) never leaks one character's appearance into others.
     */
    fun exportAsTemplateData(doc: ImageGenDocument): JsonObject = buildJsonObject {
        put("name", doc.templateName ?: "프리셋 템플릿")
        val girlTotal = doc.characters.count { it.gender == ImageGender.Girl }
        val boyTotal = doc.characters.count { it.gender == ImageGender.Boy }
        var girlIdx = 0
        var boyIdx = 0
        put(
            "characters",
            JsonArray(
                doc.characters.map { c ->
                    val slotName = if (c.gender == ImageGender.Girl) {
                        girlIdx++
                        if (girlTotal <= 1) "여" else "여 $girlIdx"
                    } else {
                        boyIdx++
                        if (boyTotal <= 1) "남" else "남 $boyIdx"
                    }
                    val structureOnlyBlocks = c.blocks.map { b ->
                        val keptText = when {
                            b.isFolder -> ""
                            b.isGenderBlock -> if (c.gender == ImageGender.Boy) "1boy" else "1girl"
                            else -> ""
                        }
                        b.copy(text = keptText)
                    }
                    buildJsonObject {
                        put("id", c.id)
                        put("name", slotName)
                        put("gender", c.gender.wireValue)
                        c.outfit?.let { put("outfit", it) }
                        put("blocks", serializeBlocks(structureOnlyBlocks))
                    }
                },
            ),
        )
        put(
            "presets",
            JsonArray(
                doc.presets.map { p ->
                    buildJsonObject {
                        put("id", p.id)
                        put("name", p.name)
                        put("imageName", p.imageName)
                        put("imageType", p.imageType)
                        if (p.note.isNotBlank()) put("note", p.note)
                        p.size?.let { s ->
                            put(
                                "size",
                                buildJsonObject {
                                    put("kind", s.kind)
                                    put("width", s.width)
                                    put("height", s.height)
                                },
                            )
                        }
                        if (p.assetPrompt.isNotBlank()) put("assetPrompt", p.assetPrompt)
                        if (p.assetNegative.isNotBlank()) put("assetNegative", p.assetNegative)
                        put(
                            "chars",
                            JsonArray(
                                p.chars.map { slot ->
                                    buildJsonObject {
                                        put("slotId", slot.slotId)
                                        put("gender", slot.gender.wireValue)
                                        slot.characterId?.let { put("characterId", it) }
                                        put("blocks", JsonArray(slot.blocks.map(::JsonPrimitive)))
                                        if (slot.prompt.isNotBlank()) put("prompt", slot.prompt)
                                        if (slot.negative.isNotBlank()) put("negative", slot.negative)
                                        put(
                                            "pos",
                                            buildJsonObject {
                                                put("mode", slot.pos.mode)
                                                if (slot.pos.mode == "custom") {
                                                    put("col", slot.pos.col)
                                                    put("row", slot.pos.row)
                                                }
                                            },
                                        )
                                    }
                                },
                            ),
                        )
                    }
                },
            ),
        )
    }

    /** Generates a single free-prompt image for the selected character (icon/test image). */
    fun generateFreeImage(characterId: String, imageCharId: String) {
        val client = novelAiClient ?: return
        val styleRepo = artStyleRepository ?: return
        val corScope = scope ?: return
        if (activeGenJobs[characterId]?.isActive == true) return

        val job = corScope.launch {
            try {
                val doc = load(characterId)
                val target = doc.characters.firstOrNull { it.id == imageCharId }
                    ?: error("선택된 이미지 캐릭터가 없어요.")
                val style = styleRepo.currentStyle.value
                setProgress(characterId, ImageGenProgress(running = true, label = "${target.name} 이미지 생성 중", done = 0, total = 1))

                val seed = resolveSeed(doc)
                val naiJob = buildFreeJob(target, style)
                val png = backgroundWorkRepository?.withJob("gen_$characterId", "${target.name} 이미지 생성 중") {
                    client.generate(style, naiJob, seed)
                } ?: client.generate(style, naiJob, seed)

                val fileName = "free_${target.id}_${System.currentTimeMillis()}.png"
                withContext(Dispatchers.IO) {
                    imageFile(characterId, fileName).writeBytes(png)
                }
                mutate(characterId) { cur ->
                    cur.copy(previewImage = fileName, lastSeed = seed)
                }
                setProgress(characterId, ImageGenProgress())
            } catch (ce: CancellationException) {
                setProgress(characterId, ImageGenProgress())
                throw ce
            } catch (t: Throwable) {
                setProgress(characterId, ImageGenProgress(error = t.message ?: t.javaClass.simpleName))
            } finally {
                activeGenJobs.remove(characterId)
            }
        }
        activeGenJobs[characterId] = job
    }

    /**
     * Generates images for one or more presets sequentially, pausing 150~250ms between requests
     * (0.1~0.3s delay as requested) and reporting progress to [BackgroundWorkRepository].
     */
    fun generatePresetsQueue(characterId: String, presetIds: List<String>) {
        if (presetIds.isEmpty()) return
        val client = novelAiClient ?: return
        val styleRepo = artStyleRepository ?: return
        val corScope = scope ?: return
        if (activeGenJobs[characterId]?.isActive == true) return

        val job = corScope.launch {
            val total = presetIds.size
            try {
                backgroundWorkRepository?.startJob("gen_$characterId", "프리셋 이미지 생성", "0 / $total", total)
                for ((idx, pid) in presetIds.withIndex()) {
                    val doc = load(characterId)
                    val preset = doc.presets.firstOrNull { it.id == pid } ?: continue
                    val style = styleRepo.currentStyle.value
                    setProgress(
                        characterId,
                        ImageGenProgress(running = true, label = "${preset.name} (${idx + 1}/$total)", done = idx, total = total),
                    )
                    backgroundWorkRepository?.updateJob("gen_$characterId", "${preset.name} (${idx + 1}/$total)", done = idx, total = total)

                    val seed = resolveSeed(doc)
                    val naiJob = buildPresetJob(doc, preset, style)
                    val png = client.generate(style, naiJob, seed)

                    val fileName = "${pid}_${System.currentTimeMillis()}.png"
                    withContext(Dispatchers.IO) {
                        imageFile(characterId, fileName).writeBytes(png)
                    }
                    val imgId = CardFields.shortId("i")
                    mutate(characterId) { cur ->
                        cur.copy(
                            lastSeed = seed,
                            presets = cur.presets.map { p ->
                                if (p.id != pid) p
                                else p.copy(images = p.images + ImagePresetImage(id = imgId, file = fileName, selected = false))
                            },
                        )
                    }
                    if (idx < presetIds.lastIndex) {
                        delay(Random.nextLong(120L, 280L))
                    }
                }
                setProgress(characterId, ImageGenProgress())
            } catch (ce: CancellationException) {
                setProgress(characterId, ImageGenProgress())
                throw ce
            } catch (t: Throwable) {
                setProgress(characterId, ImageGenProgress(error = t.message ?: t.javaClass.simpleName))
            } finally {
                backgroundWorkRepository?.finishJob("gen_$characterId")
                activeGenJobs.remove(characterId)
            }
        }
        activeGenJobs[characterId] = job
    }

    private fun resolveSeed(doc: ImageGenDocument): Long =
        if (doc.seedFixed && doc.lastSeed != null) doc.lastSeed else Random.nextLong(1L, 4_294_967_295L)

    internal fun buildFreeJob(
        target: ImageCharacter,
        style: space.sgu.next.data.style.ArtStyleConfig,
    ): NaiGenerateJob {
        val activeFolder = activeOutfitFolderName(target)
        val activeFolderNorm = activeFolder?.let(ImageGenNames::normalize)
        val undressTop = target.blocks.any { !it.isFolder && it.enabled && isUndressedTop(it.path) }
        val undressBot = target.blocks.any { !it.isFolder && it.enabled && isUndressedBottom(it.path) }

        val activeBlocks = target.blocks.filter { b ->
            if (b.isFolder || !b.enabled) return@filter false
            if (b.folder.isNullOrBlank()) {
                // Top-level block: always active unless it's a clothed top/bottom overridden by undressed
                if (undressTop && isClothedTop(b.path)) return@filter false
                if (undressBot && isClothedBottom(b.path)) return@filter false
                true
            } else {
                // Outfit folder child: only active folder participates, and (탈의) has top priority
                if (activeFolderNorm == null || ImageGenNames.normalize(b.folder) != activeFolderNorm) return@filter false
                if (undressTop && undressBot) return@filter false
                if (undressTop && isClothedTop(b.path)) return@filter false
                if (undressBot && isClothedBottom(b.path)) return@filter false
                true
            }
        }
        val posBlocks = activeBlocks.filterNot { it.isNegative }.map { it.text }
        val negBlocks = activeBlocks.filter { it.isNegative }.map { it.text }

        val basePrompt = NovelAiImageClient.joinTags(style.prompt, target.freePrompt, style.quality)
        val baseNeg = NovelAiImageClient.joinTags(style.negative, target.freeNegative)
        val charPrompt = NovelAiImageClient.joinTags(*posBlocks.toTypedArray())
        val charNeg = NovelAiImageClient.joinTags(*negBlocks.toTypedArray())
        val sz = target.size ?: ImageSizeSpec.Portrait
        return NaiGenerateJob(
            basePrompt = basePrompt,
            baseNegative = baseNeg,
            width = sz.width,
            height = sz.height,
            chars = listOf(NaiCharPrompt(prompt = charPrompt, negative = charNeg)),
        )
    }

    internal fun buildPresetJob(
        doc: ImageGenDocument,
        preset: ImagePreset,
        style: space.sgu.next.data.style.ArtStyleConfig,
    ): NaiGenerateJob {
        val basePrompt = NovelAiImageClient.joinTags(style.prompt, preset.assetPrompt, style.quality)
        val baseNeg = NovelAiImageClient.joinTags(style.negative, preset.assetNegative)
        val charJobs = preset.chars.map { slot ->
            val owner = slot.characterId?.let { id -> doc.characters.firstOrNull { it.id == id } }
            val selectedPos = mutableListOf<String>()
            val selectedNeg = mutableListOf<String>()
            if (owner != null) {
                // (탈의) has top priority over any outfit folder
                val undressTop = slot.blocks.any { isUndressedTop(it) }
                val undressBot = slot.blocks.any { isUndressedBottom(it) }
                val activeFolder = activeOutfitFolderName(owner)
                val folderChildren = activeFolder?.let { owner.childrenOf(it) }.orEmpty()

                for (path in slot.blocks) {
                    val b: ImageTagBlock? = when {
                        isClothedTop(path) -> {
                            if (undressTop) null
                            else folderChildren.firstOrNull { isClothedTop(it.path) } ?: owner.findBlockByPath(path)
                        }
                        isClothedBottom(path) -> {
                            if (undressBot) null
                            else folderChildren.firstOrNull { isClothedBottom(it.path) } ?: owner.findBlockByPath(path)
                        }
                        else -> owner.findBlockByPath(path)
                    }
                    if (b == null || b.isFolder || b.text.isBlank()) continue
                    if (b.isNegative) selectedNeg.add(b.text) else selectedPos.add(b.text)
                }
            }
            NaiCharPrompt(
                prompt = NovelAiImageClient.joinTags(*selectedPos.toTypedArray(), slot.prompt),
                negative = NovelAiImageClient.joinTags(*selectedNeg.toTypedArray(), slot.negative),
                center = NovelAiImageClient.slotCenter(slot.pos),
            )
        }
        val sz = preset.size ?: ImageSizeSpec.Portrait
        return NaiGenerateJob(
            basePrompt = basePrompt,
            baseNegative = baseNeg,
            width = sz.width,
            height = sz.height,
            chars = charJobs,
        )
    }

    private fun activeOutfitFolderName(char: ImageCharacter): String? =
        char.topLevelBlocks().firstOrNull { it.isFolder && it.enabled }?.name
            ?: char.topLevelBlocks().firstOrNull { it.isFolder && ImageGenNames.normalize(it.name) == "기본의상" }?.name
            ?: char.topLevelBlocks().firstOrNull { it.isFolder }?.name

    /**
     * Applies a single AI edit operation to `imagegen.json`.
     * Strictly enforces the "no AI deletion" rule: any `remove*` op is rejected.
     */
    suspend fun applyAiEdit(
        characterId: String,
        field: String,
        op: String,
        targetId: String?,
        value: JsonObject?,
    ): Result<String> {
        val opLower = op.trim().lowercase()
        if (opLower.startsWith("remove") || opLower == "delete") {
            return Result.failure(IllegalArgumentException("AI는 이미지 캐릭터·블록·폴더·프리셋·자리를 삭제할 수 없습니다 (사용자 전용)."))
        }
        return runCatching {
            when (field) {
                "genCharacters" -> applyCharacterAiEdit(characterId, opLower, targetId, value ?: JsonObject(emptyMap()))
                "genTemplate" -> applyPresetAiEdit(characterId, opLower, targetId, value ?: JsonObject(emptyMap()))
                "genFree" -> applyFreeAiEdit(characterId, opLower, targetId, value ?: JsonObject(emptyMap()))
                else -> error("지원하지 않는 이미지 편집 필드: $field")
            }
        }
    }

    private suspend fun applyCharacterAiEdit(
        characterId: String,
        op: String,
        targetId: String?,
        v: JsonObject,
    ): String = when (op) {
        "add", "add_character" -> {
            val gender = ImageGender.fromWire(v.stringOrNull("gender"))
            val id = addCharacter(characterId, v.string("name"), gender)
            applyBlocksPatch(characterId, id, v)
            "이미지 캐릭터 추가 ($id)"
        }
        "patch", "update", "update_character" -> {
            val cid = resolveCharId(characterId, targetId) ?: error("대상 이미지 캐릭터를 찾지 못했어요.")
            mutate(characterId) { doc ->
                doc.copy(
                    characters = doc.characters.map { c ->
                        if (c.id != cid) c
                        else c.copy(
                            name = v.stringOrNull("name")?.trim()?.takeIf(String::isNotEmpty) ?: c.name,
                            outfit = v.stringOrNull("outfit") ?: c.outfit,
                            freePrompt = v.stringOrNull("freePrompt") ?: c.freePrompt,
                            freeNegative = v.stringOrNull("freeNegative") ?: c.freeNegative,
                        )
                    },
                )
            }
            applyBlocksPatch(characterId, cid, v)
            "이미지 캐릭터 수정 ($cid)"
        }
        "add_block" -> {
            val cid = resolveCharId(characterId, targetId) ?: error("대상 이미지 캐릭터를 찾지 못했어요.")
            val path = addBlock(
                characterId = characterId,
                imageCharId = cid,
                name = v.string("name"),
                type = ImageBlockType.fromWire(v.stringOrNull("type")),
                text = v.string("text"),
                folderName = v.stringOrNull("folder") ?: v.stringOrNull("folderId"),
            )
            "블록 추가 ($path)"
        }
        "update_block" -> {
            val cid = resolveCharId(characterId, targetId) ?: error("대상 이미지 캐릭터를 찾지 못했어요.")
            val path = v.stringOrNull("block") ?: v.stringOrNull("blockId") ?: error("수정할 블록 경로(block)가 없어요.")
            updateBlock(
                characterId = characterId,
                imageCharId = cid,
                oldPath = path,
                newName = v.stringOrNull("name"),
                newType = v.stringOrNull("type")?.let { ImageBlockType.fromWire(it) },
                newText = v.stringOrNull("text"),
                newFolder = if ("folder" in v) v.stringOrNull("folder") else KEEP_FOLDER,
            )
            "블록 수정 ($path)"
        }
        else -> error("허용되지 않은 genCharacters op: $op")
    }

    /**
     * Applies flat `blocks: {"경로": "태그"}` and `negative: {"배제 태그": "..."}` maps
     * (and also accepts legacy array `blocks: [{name, type, text, folder}]`).
     * Automatically creates missing parent folders and blocks; never deletes existing blocks.
     */
    private suspend fun applyBlocksPatch(characterId: String, imageCharId: String, v: JsonObject) {
        suspend fun upsertPath(rawPath: String, text: String, type: ImageBlockType) {
            val parts = rawPath.split("/", limit = 2).map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.isEmpty()) return
            val doc = load(characterId)
            val charObj = doc.characters.firstOrNull { it.id == imageCharId } ?: return
            val existing = charObj.findBlockByPath(rawPath)
            if (existing != null) {
                updateBlock(
                    characterId = characterId,
                    imageCharId = imageCharId,
                    oldPath = existing.path,
                    newText = text,
                )
            } else if (parts.size == 2) {
                val (folderName, blockName) = parts
                val folderExists = charObj.topLevelBlocks().any {
                    it.isFolder && ImageGenNames.normalize(it.name) == ImageGenNames.normalize(folderName)
                }
                if (!folderExists) {
                    addBlock(characterId, imageCharId, folderName, ImageBlockType.Folder)
                }
                addBlock(characterId, imageCharId, blockName, type, text, folderName = folderName)
            } else {
                addBlock(characterId, imageCharId, parts[0], type, text)
            }
        }

        when (val blocksEl = v["blocks"]) {
            is JsonObject -> {
                for ((path, el) in blocksEl) {
                    val text = (el as? JsonPrimitive)?.contentOrNull ?: continue
                    upsertPath(path, text, ImageBlockType.Prompt)
                }
            }
            is JsonArray -> {
                for (b in blocksEl.mapNotNull { it as? JsonObject }) {
                    val type = ImageBlockType.fromWire(b.stringOrNull("type"))
                    val folder = b.stringOrNull("folder")
                    val name = b.string("name")
                    if (type == ImageBlockType.Folder) {
                        addBlock(characterId, imageCharId, name, ImageBlockType.Folder)
                    } else {
                        val path = if (folder.isNullOrBlank()) name else "$folder/$name"
                        upsertPath(path, b.string("text"), type)
                    }
                }
            }
            else -> Unit
        }

        (v["negative"] as? JsonObject)?.forEach { (path, el) ->
            val text = (el as? JsonPrimitive)?.contentOrNull ?: return@forEach
            upsertPath(path, text, ImageBlockType.Negative)
        }
    }

    private suspend fun applyPresetAiEdit(
        characterId: String,
        op: String,
        targetId: String?,
        v: JsonObject,
    ): String = when (op) {
        "add" -> {
            val doc = load(characterId)
            val takenSlots = doc.presets.flatMap { it.chars }.map { it.slotId }.toMutableSet()
            val slots = v.objList("chars").map { co ->
                val sid = co.stringOrNull("slotId")?.takeIf(String::isNotBlank)
                    ?: ImageGenNames.newSlotId(takenSlots).also { takenSlots.add(it) }
                val cid = co.stringOrNull("characterId")?.takeIf(String::isNotBlank)
                val matchedChar = cid?.let { id -> doc.characters.firstOrNull { it.id == id } }
                val gender = co.stringOrNull("gender")?.let(ImageGender::fromWire) ?: matchedChar?.gender ?: ImageGender.Girl
                val rawBlocks = co.stringList("blocks").ifEmpty { co.stringList("blockIds") }
                ImagePresetSlot(
                    slotId = sid,
                    gender = gender,
                    characterId = cid,
                    blocks = expandBlockRefs(matchedChar, rawBlocks),
                    prompt = co.string("prompt"),
                    negative = co.string("negative"),
                    pos = parsePosElement(co["pos"]),
                )
            }
            val pid = addPreset(
                characterId = characterId,
                name = v.string("name"),
                assetPrompt = v.string("assetPrompt"),
                chars = slots,
                note = v.string("note"),
            )
            "프리셋 추가 ($pid)"
        }
        "patch", "update" -> {
            val pid = targetId?.takeIf(String::isNotBlank) ?: error("수정할 프리셋 id가 없어요.")
            mutate(characterId) { doc ->
                val takenSlots = doc.presets.flatMap { it.chars }.map { it.slotId }.toMutableSet()
                doc.copy(
                    presets = doc.presets.map { p ->
                        if (p.id != pid) return@map p
                        val mergedChars = if ("chars" !in v) {
                            p.chars
                        } else {
                            // Merge by slotId so existing slots are never silently deleted by AI
                            val incoming = v.objList("chars")
                            val bySlot = p.chars.associateBy { it.slotId }.toMutableMap()
                            val ordered = mutableListOf<ImagePresetSlot>()
                            for (co in incoming) {
                                val sid = co.stringOrNull("slotId")?.takeIf(String::isNotBlank)
                                    ?: ImageGenNames.newSlotId(takenSlots).also { takenSlots.add(it) }
                                val prev = bySlot.remove(sid)
                                val cid = if ("characterId" in co) co.stringOrNull("characterId") else prev?.characterId
                                val matchedChar = cid?.let { id -> doc.characters.firstOrNull { it.id == id } }
                                val gender = co.stringOrNull("gender")?.let(ImageGender::fromWire)
                                    ?: prev?.gender
                                    ?: matchedChar?.gender
                                    ?: ImageGender.Girl
                                ordered.add(
                                    ImagePresetSlot(
                                        slotId = sid,
                                        gender = gender,
                                        characterId = cid,
                                        blocks = if ("blocks" in co || "blockIds" in co) {
                                            expandBlockRefs(matchedChar, co.stringList("blocks").ifEmpty { co.stringList("blockIds") })
                                        } else {
                                            prev?.blocks ?: emptyList()
                                        },
                                        prompt = co.stringOrNull("prompt") ?: prev?.prompt.orEmpty(),
                                        negative = co.stringOrNull("negative") ?: prev?.negative.orEmpty(),
                                        pos = co["pos"]?.let(::parsePosElement) ?: prev?.pos ?: ImageSlotPos(),
                                    ),
                                )
                            }
                            // Preserve any untouched existing slots (AI cannot delete slots)
                            ordered.addAll(bySlot.values)
                            ordered
                        }
                        p.copy(
                            name = v.stringOrNull("name")?.takeIf(String::isNotBlank) ?: p.name,
                            imageName = v.stringOrNull("imageName") ?: p.imageName,
                            imageType = v.stringOrNull("imageType") ?: p.imageType,
                            note = v.stringOrNull("note")?.let(ImagePreset::sanitizeNote) ?: p.note,
                            assetPrompt = v.stringOrNull("assetPrompt") ?: p.assetPrompt,
                            assetNegative = v.stringOrNull("assetNegative") ?: p.assetNegative,
                            chars = mergedChars,
                        )
                    },
                )
            }
            "프리셋 수정 ($pid)"
        }
        else -> error("허용되지 않은 genTemplate op: $op")
    }

    private suspend fun applyFreeAiEdit(
        characterId: String,
        op: String,
        targetId: String?,
        v: JsonObject,
    ): String {
        if (op != "patch" && op != "update") error("허용되지 않은 genFree op: $op")
        val cid = resolveCharId(characterId, targetId) ?: error("대상 이미지 캐릭터를 찾지 못했어요.")
        mutate(characterId) { doc ->
            doc.copy(
                characters = doc.characters.map { c ->
                    if (c.id != cid) return@map c
                    val activeSet = if ("activeBlocks" in v || "blockIds" in v || "blocks" in v) {
                        val raw = v.stringList("activeBlocks")
                            .ifEmpty { v.stringList("blockIds") }
                            .ifEmpty { v.stringList("blocks") }
                        expandBlockRefs(c, raw)
                            .map(ImageGenNames::normalizePath)
                            .toSet()
                    } else {
                        null
                    }
                    c.copy(
                        freePrompt = v.stringOrNull("freePrompt") ?: c.freePrompt,
                        freeNegative = v.stringOrNull("freeNegative") ?: c.freeNegative,
                        blocks = if (activeSet == null) {
                            c.blocks
                        } else {
                            c.blocks.map { b ->
                                if (b.isFolder) b else b.copy(enabled = b.normalizedPath in activeSet)
                            }
                        },
                    )
                },
            )
        }
        return "자유 프롬프트 수정 ($cid)"
    }

    private suspend fun resolveCharId(characterId: String, idOrName: String?): String? {
        if (idOrName.isNullOrBlank()) return null
        val doc = load(characterId)
        val norm = ImageGenNames.normalize(idOrName)
        return doc.characters.firstOrNull { it.id == idOrName }?.id
            ?: doc.characters.firstOrNull { ImageGenNames.normalize(it.name) == norm }?.id
    }

    private suspend fun mutate(
        characterId: String,
        transform: (ImageGenDocument) -> ImageGenDocument,
    ): ImageGenDocument = mutexFor(characterId).withLock {
        val file = imageGenFile(characterId)
        val current = flows[characterId]?.value ?: run {
            val raw = AtomicFileStore.readTextOrNull(file)
            parseDocument(JsonCodec.parseObjectOrNull(raw) ?: JsonObject(emptyMap()))
        }
        val next = transform(current)
        val encoded = serializeDocument(next)
        AtomicFileStore.writeTextAtomic(file, JsonCodec.encode(encoded))
        val saved = next.copy(rawRoot = encoded)
        flows.computeIfAbsent(characterId) { MutableStateFlow(saved) }.value = saved
        saved
    }

    companion object {
        private const val KEEP_FOLDER = "__KEEP_FOLDER__"

        /**
         * Expands folder-name shorthand (e.g. `"교복"`) to all child block paths (`"교복/블레이저"`, ...),
         * while matching whitespace-insensitively against [character].
         */
        private fun expandBlockRefs(character: ImageCharacter?, refs: List<String>): List<String> {
            if (character == null) return refs
            val out = LinkedHashSet<String>()
            for (ref in refs) {
                val trimmed = ref.trim()
                if (trimmed.isEmpty()) continue
                val norm = ImageGenNames.normalize(trimmed)
                val folder = character.topLevelBlocks().firstOrNull {
                    it.isFolder && ImageGenNames.normalize(it.name) == norm
                }
                if (folder != null) {
                    character.childrenOf(folder.name).forEach { out.add(it.path) }
                } else {
                    out.add(character.findBlockByPath(trimmed)?.path ?: trimmed)
                }
            }
            return out.toList()
        }

        private fun parsePosElement(el: JsonElement?): ImageSlotPos = when (el) {
            is JsonPrimitive -> {
                val s = el.contentOrNull?.trim().orEmpty()
                if (s.isEmpty() || s.equals("auto", ignoreCase = true)) {
                    ImageSlotPos()
                } else {
                    val parts = s.split(",").mapNotNull { it.trim().toIntOrNull() }
                    if (parts.size >= 2) {
                        ImageSlotPos(
                            mode = "custom",
                            col = parts[0].coerceIn(0, 4),
                            row = parts[1].coerceIn(0, 4),
                        )
                    } else {
                        ImageSlotPos()
                    }
                }
            }
            is JsonObject -> parsePos(el)
            else -> ImageSlotPos()
        }

        /**
         * Serializes [doc] for the AI prompt (`genCharacters`, `genTemplate`, `genFree`) using the
         * compact flattened v2 schema:
         * - `blocks`: flat `{"경로": "태그"}` map (non-empty prompt blocks)
         * - `empty`: one-line list of empty block paths so AI knows what exists without wasting tokens
         * - `negative`: flat `{"배제 태그": "..."}` map (omitted when [hideNegative] is true for V5M)
         * - `pos`: compact `"col,row"` string (omitted when auto)
         */
        fun serializeForAi(
            doc: ImageGenDocument,
            field: String,
            hideNegative: Boolean = false,
            includeAvailableCharacters: Boolean = true,
            compactViewOnly: Boolean = false,
        ): String {
            if (field == "genTemplate" && compactViewOnly) {
                if (doc.presets.isEmpty()) return "[]"
                return doc.presets.joinToString("\n") { p ->
                    val assetName = p.imageName.trim().ifBlank { p.name.trim() }.ifBlank { p.id }
                    val notePart = p.note.trim().takeIf(String::isNotBlank)?.let { ": $it" }.orEmpty()
                    "- $assetName$notePart"
                }
            }
            val payload: JsonElement = when (field) {
                "genCharacters" -> buildJsonObject {
                    put(
                        "characters",
                        buildJsonArray {
                            doc.characters.forEach { c ->
                                val promptMap = LinkedHashMap<String, JsonElement>()
                                val negMap = LinkedHashMap<String, JsonElement>()
                                val emptyPaths = mutableListOf<String>()
                                for (b in c.blocks) {
                                    if (b.isFolder) continue
                                    if (b.isNegative) {
                                        if (!hideNegative) {
                                            if (b.text.isNotBlank()) negMap[b.path] = JsonPrimitive(b.text)
                                            else emptyPaths.add(b.path)
                                        }
                                    } else {
                                        if (b.text.isNotBlank()) promptMap[b.path] = JsonPrimitive(b.text)
                                        else emptyPaths.add(b.path)
                                    }
                                }
                                add(
                                    buildJsonObject {
                                        put("id", c.id)
                                        put("name", c.name)
                                        put("gender", c.gender.wireValue)
                                        c.size?.takeIf { it != ImageSizeSpec.Portrait }?.let { sz ->
                                            put("size", encodeSize(sz))
                                        }
                                        c.outfit?.takeIf(String::isNotBlank)?.let { put("outfit", it) }
                                        if (promptMap.isNotEmpty()) put("blocks", JsonObject(promptMap))
                                        if (negMap.isNotEmpty()) put("negative", JsonObject(negMap))
                                        if (emptyPaths.isNotEmpty()) {
                                            put("empty", JsonArray(emptyPaths.map(::JsonPrimitive)))
                                        }
                                    },
                                )
                            }
                        },
                    )
                }
                "genTemplate" -> buildJsonObject {
                    if (includeAvailableCharacters) {
                        put(
                            "availableCharacters",
                            buildJsonArray {
                                doc.characters.forEach { c ->
                                    add(
                                        buildJsonObject {
                                            put("id", c.id)
                                            put("name", c.name)
                                            put("gender", c.gender.wireValue)
                                            put(
                                                "blocks",
                                                buildJsonArray {
                                                    c.blocks.filterNot { it.isFolder }
                                                        .filterNot { hideNegative && it.isNegative }
                                                        .forEach { add(JsonPrimitive(it.path)) }
                                                },
                                            )
                                        },
                                    )
                                }
                            },
                        )
                    }
                    put(
                        "presets",
                        buildJsonArray {
                            doc.presets.forEach { p ->
                                add(
                                    buildJsonObject {
                                        put("id", p.id)
                                        put("name", p.name)
                                        if (p.imageName.isNotBlank() && p.imageName != p.name) {
                                            put("imageName", p.imageName)
                                        }
                                        if (p.imageType.isNotBlank() && p.imageType != "asset") {
                                            put("imageType", p.imageType)
                                        }
                                        if (p.note.isNotBlank()) {
                                            put("note", p.note)
                                        }
                                        p.size?.takeIf { it != ImageSizeSpec.Portrait }?.let {
                                            put("size", encodeSize(it))
                                        }
                                        if (p.assetPrompt.isNotBlank()) put("assetPrompt", p.assetPrompt)
                                        if (!hideNegative && p.assetNegative.isNotBlank()) {
                                            put("assetNegative", p.assetNegative)
                                        }
                                        put(
                                            "chars",
                                            buildJsonArray {
                                                p.chars.forEach { s ->
                                                    add(
                                                        buildJsonObject {
                                                            put("slotId", s.slotId)
                                                            put("gender", s.gender.wireValue)
                                                            put("characterId", s.characterId?.let(::JsonPrimitive) ?: JsonNull)
                                                            if (s.blocks.isNotEmpty()) {
                                                                put("blocks", JsonArray(s.blocks.map(::JsonPrimitive)))
                                                            }
                                                            if (s.prompt.isNotBlank()) put("prompt", s.prompt)
                                                            if (!hideNegative && s.negative.isNotBlank()) {
                                                                put("negative", s.negative)
                                                            }
                                                            if (s.pos.mode != "auto") {
                                                                put("pos", "${s.pos.col},${s.pos.row}")
                                                            }
                                                        },
                                                    )
                                                }
                                            },
                                        )
                                    },
                                )
                            }
                        },
                    )
                }
                "genFree" -> buildJsonArray {
                    doc.characters.forEach { c ->
                        add(
                            buildJsonObject {
                                put("id", c.id)
                                put("name", c.name)
                                if (c.freePrompt.isNotBlank()) put("freePrompt", c.freePrompt)
                                if (!hideNegative && c.freeNegative.isNotBlank()) {
                                    put("freeNegative", c.freeNegative)
                                }
                                put(
                                    "activeBlocks",
                                    buildJsonArray {
                                        c.blocks.filter { !it.isFolder && it.enabled }
                                            .filterNot { hideNegative && it.isNegative }
                                            .forEach { add(JsonPrimitive(it.path)) }
                                    },
                                )
                            },
                        )
                    }
                }
                else -> JsonObject(emptyMap())
            }
            return JsonCodec.encode(payload)
        }

        private fun parseDocument(root: JsonObject): ImageGenDocument {
            val characters = root.objList("characters").map { co -> parseCharacter(co) }
            val presets = parsePresets(root.objList("presets"), characters.associateBy { it.id })

            val rawSessions = root.obj("templateSessions")
            val sessions = buildMap {
                rawSessions?.forEach { (key, elem) ->
                    val so = elem as? JsonObject ?: return@forEach
                    val sChars = so.objList("characters").map { co -> parseCharacter(co) }
                    val sPresets = parsePresets(so.objList("presets"), sChars.associateBy { it.id })
                    put(
                        key,
                        TemplateSessionSnapshot(
                            templateId = key,
                            templateName = so.string("templateName").ifBlank { key },
                            characters = sChars,
                            selectedCharacterId = so.stringOrNull("selectedCharacterId"),
                            presets = sPresets,
                        ),
                    )
                }
            }

            return ImageGenDocument(
                characters = characters,
                selectedCharacterId = root.stringOrNull("selectedCharacterId"),
                presets = presets,
                previewImage = root.stringOrNull("preview")?.takeIf(String::isNotBlank),
                iconGallery = root.stringList("iconGallery"),
                templateId = root.stringOrNull("templateId")?.takeIf(String::isNotBlank),
                templateName = root.stringOrNull("templateName")?.takeIf(String::isNotBlank),
                templateSessions = sessions,
                seedFixed = root.boolean("seedFixed"),
                lastSeed = root.longOrNull("lastSeed"),
                rawRoot = root,
            )
        }

        private fun parsePresets(rawPresets: List<JsonObject>, charById: Map<String, ImageCharacter>): List<ImagePreset> {
            val takenSlots = mutableSetOf<String>()
            return rawPresets.map { po ->
                val rawSlots = po.objList("chars")
                val slots = rawSlots.map { so ->
                    val sid = so.stringOrNull("slotId")
                        ?.takeIf(String::isNotBlank)
                        ?: so.stringOrNull("id")?.takeIf(String::isNotBlank)
                        ?: ImageGenNames.newSlotId(takenSlots)
                    takenSlots.add(sid)

                    val cid = so.stringOrNull("characterId")?.takeIf(String::isNotBlank)
                    val matchedChar = cid?.let { charById[it] }
                    val gender = so.stringOrNull("gender")?.let(ImageGender::fromWire)
                        ?: matchedChar?.gender
                        ?: ImageGender.Girl

                    val rawBlockRefs = so.stringList("blocks").ifEmpty { so.stringList("blockIds") }
                    val resolvedBlocks = rawBlockRefs.map { ref ->
                        matchedChar?.findBlockByPath(ref)?.path ?: ref
                    }

                    ImagePresetSlot(
                        slotId = sid,
                        gender = gender,
                        characterId = if (cid != null && matchedChar != null) cid else null,
                        blocks = resolvedBlocks,
                        prompt = so.string("prompt"),
                        negative = so.string("negative"),
                        pos = parsePos(so.obj("pos")),
                    )
                }
                val images = po.objList("images").map { im ->
                    ImagePresetImage(
                        id = im.string("id"),
                        file = im.string("file"),
                        selected = im.boolean("selected"),
                    )
                }
                ImagePreset(
                    id = po.string("id").ifBlank { ImageGenNames.newPresetId(emptyList()) },
                    name = po.string("name"),
                    imageName = po.string("imageName").ifBlank { po.string("name") },
                    imageType = po.string("imageType").ifBlank { "asset" },
                    note = ImagePreset.sanitizeNote(po.string("note")),
                    size = po.obj("size")?.let(::parseSize),
                    assetPrompt = po.string("assetPrompt"),
                    assetNegative = po.string("assetNegative"),
                    chars = slots,
                    images = images,
                )
            }
        }

        private fun parseCharacter(co: JsonObject): ImageCharacter {
            val rawBlocks = co.objList("blocks")
            // Map legacy folderId -> folder display name
            val folderNameByLegacyId = mutableMapOf<String, String>()
            rawBlocks.forEach { bo ->
                if (ImageBlockType.fromWire(bo.stringOrNull("type")) == ImageBlockType.Folder) {
                    val lid = bo.stringOrNull("id")
                    val fname = bo.string("name")
                    if (!lid.isNullOrBlank() && fname.isNotBlank()) {
                        folderNameByLegacyId[lid] = fname
                    }
                }
            }

            val blocks = rawBlocks.map { bo ->
                val type = ImageBlockType.fromWire(bo.stringOrNull("type"))
                val folderName = if (type == ImageBlockType.Folder) {
                    null
                } else {
                    bo.stringOrNull("folder")?.takeIf(String::isNotBlank)
                        ?: bo.stringOrNull("folderId")?.let { fid -> folderNameByLegacyId[fid] ?: fid.takeIf(String::isNotBlank) }
                }
                val enabled = when {
                    "enabled" in bo -> bo.boolean("enabled", true)
                    "free" in bo -> bo.boolean("free", true)
                    else -> true
                }
                ImageTagBlock(
                    name = bo.string("name").ifBlank { "블록" },
                    type = type,
                    text = bo.string("text"),
                    folder = folderName,
                    enabled = enabled,
                    legacyId = bo.stringOrNull("id"),
                )
            }

            val inferredGender = co.stringOrNull("gender")?.let(ImageGender::fromWire)
                ?: blocks.firstOrNull { it.isGenderBlock }?.let { gb ->
                    val n = ImageGenNames.normalize(gb.name)
                    if ("남" in n || gb.text.contains("boy", ignoreCase = true)) ImageGender.Boy else ImageGender.Girl
                }
                ?: ImageGender.Girl

            val rawOutfit = co.stringOrNull("outfit")
            val resolvedOutfit = rawOutfit?.let { folderNameByLegacyId[it] ?: it }

            return ImageCharacter(
                id = co.string("id").ifBlank { ImageGenNames.newCharacter("", inferredGender, emptyList()).id },
                name = co.string("name").ifBlank { "캐릭터" },
                gender = inferredGender,
                pinned = co.boolean("pinned"),
                outfit = resolvedOutfit,
                size = co.obj("size")?.let(::parseSize),
                freePrompt = co.string("freePrompt"),
                freeNegative = co.string("freeNegative"),
                blocks = blocks,
            )
        }

        private fun serializeCharactersJson(characters: List<ImageCharacter>): JsonArray = JsonArray(
            characters.map { c ->
                buildJsonObject {
                    put("id", c.id)
                    put("name", c.name)
                    put("gender", c.gender.wireValue)
                    if (c.pinned) put("pinned", true)
                    c.outfit?.takeIf(String::isNotBlank)?.let { put("outfit", it) }
                    c.size?.let { put("size", encodeSize(it)) }
                    put("freePrompt", c.freePrompt)
                    put("freeNegative", c.freeNegative)
                    put(
                        "blocks",
                        JsonArray(
                            c.blocks.map { b ->
                                buildJsonObject {
                                    put("name", b.name)
                                    put("type", b.type.wireValue)
                                    put("text", b.text)
                                    put("enabled", b.enabled)
                                    b.folder?.takeIf(String::isNotBlank)?.let { put("folder", it) }
                                }
                            },
                        ),
                    )
                }
            },
        )

        private fun serializePresetsJson(presets: List<ImagePreset>): JsonArray = JsonArray(
            presets.map { p ->
                buildJsonObject {
                    put("id", p.id)
                    put("name", p.name)
                    put("imageName", p.imageName)
                    put("imageType", p.imageType)
                    if (p.note.isNotBlank()) put("note", p.note)
                    p.size?.let { put("size", encodeSize(it)) }
                    put("assetPrompt", p.assetPrompt)
                    put("assetNegative", p.assetNegative)
                    put(
                        "chars",
                        JsonArray(
                            p.chars.map { s ->
                                buildJsonObject {
                                    put("slotId", s.slotId)
                                    put("gender", s.gender.wireValue)
                                    put("characterId", s.characterId?.let(::JsonPrimitive) ?: JsonNull)
                                    put("blocks", JsonArray(s.blocks.map(::JsonPrimitive)))
                                    put("prompt", s.prompt)
                                    put("negative", s.negative)
                                    put(
                                        "pos",
                                        buildJsonObject {
                                            put("mode", s.pos.mode)
                                            put("col", s.pos.col)
                                            put("row", s.pos.row)
                                        },
                                    )
                                }
                            },
                        ),
                    )
                    put(
                        "images",
                        JsonArray(
                            p.images.map { im ->
                                buildJsonObject {
                                    put("id", im.id)
                                    put("file", im.file)
                                    if (im.selected) put("selected", true)
                                }
                            },
                        ),
                    )
                }
            },
        )

        private fun serializeDocument(doc: ImageGenDocument): JsonObject {
            val root = doc.rawRoot.toMutableMap()
            root["characters"] = serializeCharactersJson(doc.characters)
            if (doc.selectedCharacterId != null) {
                root["selectedCharacterId"] = JsonPrimitive(doc.selectedCharacterId)
            } else {
                root.remove("selectedCharacterId")
            }
            if (doc.previewImage != null) {
                root["preview"] = JsonPrimitive(doc.previewImage)
            } else {
                root.remove("preview")
            }
            if (doc.iconGallery.isNotEmpty()) {
                root["iconGallery"] = JsonArray(doc.iconGallery.map(::JsonPrimitive))
            } else {
                root.remove("iconGallery")
            }
            if (doc.templateId != null) {
                root["templateId"] = JsonPrimitive(doc.templateId)
            } else {
                root.remove("templateId")
            }
            if (doc.templateName != null) {
                root["templateName"] = JsonPrimitive(doc.templateName)
            } else {
                root.remove("templateName")
            }
            if (doc.templateSessions.isNotEmpty()) {
                root["templateSessions"] = buildJsonObject {
                    doc.templateSessions.forEach { (key, snap) ->
                        put(
                            key,
                            buildJsonObject {
                                put("templateName", snap.templateName)
                                snap.selectedCharacterId?.let { put("selectedCharacterId", it) }
                                put("characters", serializeCharactersJson(snap.characters))
                                put("presets", serializePresetsJson(snap.presets))
                            },
                        )
                    }
                }
            } else {
                root.remove("templateSessions")
            }
            root["seedFixed"] = JsonPrimitive(doc.seedFixed)
            if (doc.lastSeed != null) {
                root["lastSeed"] = JsonPrimitive(doc.lastSeed)
            } else {
                root.remove("lastSeed")
            }
            root["presets"] = serializePresetsJson(doc.presets)
            return JsonObject(root)
        }

        internal fun isUndressedTop(path: String): Boolean {
            val leaf = ImageGenNames.normalize(path.substringAfterLast("/"))
            return leaf == "상반신(탈의)" || ("상반신" in leaf && "탈의" in leaf)
        }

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

        internal fun isClothedTop(path: String): Boolean {
            if (isUndressedTop(path)) return false
            val leaf = ImageGenNames.normalize(path.substringAfterLast("/"))
            return leaf == "상반신" || leaf == "상의" || leaf.startsWith("상반신") || leaf.startsWith("상의")
        }

        internal fun isUndressedBottom(path: String): Boolean {
            val leaf = ImageGenNames.normalize(path.substringAfterLast("/"))
            return leaf == "하반신(탈의)" || ("하반신" in leaf && "탈의" in leaf)
        }

        internal fun isClothedBottom(path: String): Boolean {
            if (isUndressedBottom(path)) return false
            val leaf = ImageGenNames.normalize(path.substringAfterLast("/"))
            return leaf == "하반신" || leaf == "하의" || leaf.startsWith("하반신") || leaf.startsWith("하의")
        }

        private fun firstFreeGridCell(existing: List<ImagePresetSlot>): ImageSlotPos {
            val occupied = existing.filter { it.pos.mode == "custom" }.map { it.pos.col to it.pos.row }.toSet()
            val (c, r) = findFirstFreeCell(occupied)
            return ImageSlotPos("custom", c, r)
        }

        private fun findFirstFreeCell(occupied: Set<Pair<Int, Int>>): Pair<Int, Int> {
            val preferred = listOf(2 to 2, 1 to 2, 3 to 2, 2 to 1, 2 to 3)
            preferred.firstOrNull { it !in occupied }?.let { return it }
            for (r in 0..4) {
                for (c in 0..4) {
                    if ((c to r) !in occupied) return c to r
                }
            }
            return 2 to 2
        }

        private fun parseSize(obj: JsonObject): ImageSizeSpec = ImageSizeSpec(
            kind = obj.string("kind").ifBlank { "portrait" },
            width = (obj["w"] as? JsonPrimitive)?.doubleOrNull?.toInt() ?: 832,
            height = (obj["h"] as? JsonPrimitive)?.doubleOrNull?.toInt() ?: 1216,
        )

        private fun encodeSize(sz: ImageSizeSpec): JsonObject = buildJsonObject {
            put("kind", sz.kind)
            put("w", sz.width)
            put("h", sz.height)
        }

        private fun parsePos(obj: JsonObject?): ImageSlotPos {
            if (obj == null) return ImageSlotPos()
            return ImageSlotPos(
                mode = obj.string("mode").ifBlank { "auto" },
                col = (obj["col"] as? JsonPrimitive)?.doubleOrNull?.toInt() ?: 0,
                row = (obj["row"] as? JsonPrimitive)?.doubleOrNull?.toInt() ?: 0,
            )
        }
    }
}
