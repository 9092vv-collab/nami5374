package space.sgu.next.data.image

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
import space.sgu.next.core.storage.obj
import space.sgu.next.core.storage.objList
import space.sgu.next.core.storage.string
import space.sgu.next.core.storage.stringList
import space.sgu.next.core.storage.stringOrNull
import java.io.File
import java.util.concurrent.ConcurrentHashMap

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
) {
    private val flows = ConcurrentHashMap<String, MutableStateFlow<ImageGenDocument>>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    private fun mutexFor(characterId: String): Mutex =
        locks.computeIfAbsent(characterId) { Mutex() }

    fun imageGenFile(characterId: String): File =
        File(File(charactersRoot, characterId), "imagegen.json")

    fun stateFor(characterId: String): StateFlow<ImageGenDocument> =
        flows.computeIfAbsent(characterId) { MutableStateFlow(ImageGenDocument()) }.asStateFlow()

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

    suspend fun toggleBlock(characterId: String, imageCharId: String, blockPath: String) {
        val target = ImageGenNames.normalizePath(blockPath)
        mutate(characterId) { doc ->
            doc.copy(
                characters = doc.characters.map { c ->
                    if (c.id != imageCharId) c
                    else c.copy(
                        blocks = c.blocks.map { b ->
                            if (b.normalizedPath == target) b.copy(enabled = !b.enabled) else b
                        },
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
    ): String {
        var newId = ""
        mutate(characterId) { doc ->
            newId = ImageGenNames.newPresetId(doc.presets.map { it.id })
            val preset = ImagePreset(
                id = newId,
                name = name.trim().ifEmpty { "프리셋 ${doc.presets.size + 1}" },
                assetPrompt = assetPrompt,
                chars = chars,
            )
            doc.copy(presets = doc.presets + preset)
        }
        return newId
    }

    /** Deletes a preset (user-only action). */
    suspend fun deletePreset(characterId: String, presetId: String) {
        mutate(characterId) { doc ->
            doc.copy(presets = doc.presets.filterNot { it.id == presetId })
        }
    }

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
        ): String {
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
            val rawChars = root.objList("characters")
            val characters = rawChars.map { co -> parseCharacter(co) }
            val charById = characters.associateBy { it.id }

            val takenSlots = mutableSetOf<String>()
            val presets = root.objList("presets").map { po ->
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
                    size = po.obj("size")?.let(::parseSize),
                    assetPrompt = po.string("assetPrompt"),
                    assetNegative = po.string("assetNegative"),
                    chars = slots,
                    images = images,
                )
            }

            return ImageGenDocument(
                characters = characters,
                selectedCharacterId = root.stringOrNull("selectedCharacterId"),
                presets = presets,
                rawRoot = root,
            )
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

        private fun serializeDocument(doc: ImageGenDocument): JsonObject {
            val root = doc.rawRoot.toMutableMap()
            root["characters"] = JsonArray(
                doc.characters.map { c ->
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
            if (doc.selectedCharacterId != null) {
                root["selectedCharacterId"] = JsonPrimitive(doc.selectedCharacterId)
            } else {
                root.remove("selectedCharacterId")
            }
            root["presets"] = JsonArray(
                doc.presets.map { p ->
                    buildJsonObject {
                        put("id", p.id)
                        put("name", p.name)
                        put("imageName", p.imageName)
                        put("imageType", p.imageType)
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
            return JsonObject(root)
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
