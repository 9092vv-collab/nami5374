package space.sgu.next.data.image

import kotlinx.serialization.json.JsonObject
import space.sgu.next.data.character.CardFields

enum class ImageGender(val wireValue: String, val label: String, val defaultTag: String) {
    Girl("girl", "여", "1girl"),
    Boy("boy", "남", "1boy");

    companion object {
        fun fromWire(value: String?): ImageGender = when (value?.trim()?.lowercase()) {
            "boy", "male", "m", "남" -> Boy
            else -> Girl
        }
    }
}

enum class ImageBlockType(val wireValue: String, val label: String) {
    Prompt("prompt", "태그"),
    Negative("negative", "배제 태그"),
    Folder("folder", "폴더");

    companion object {
        fun fromWire(value: String?): ImageBlockType = when (value?.trim()?.lowercase()) {
            "negative" -> Negative
            "folder" -> Folder
            else -> Prompt
        }
    }
}

data class ImageSizeSpec(
    val kind: String = "portrait",
    val width: Int = 832,
    val height: Int = 1216,
) {
    val label: String
        get() = when (kind) {
            "portrait" -> "세로 832×1216"
            "landscape" -> "가로 1216×832"
            "square" -> "정사각 1024×1024"
            else -> "${width}×${height}"
        }

    companion object {
        val Portrait = ImageSizeSpec("portrait", 832, 1216)
        val Landscape = ImageSizeSpec("landscape", 1216, 832)
        val Square = ImageSizeSpec("square", 1024, 1024)
    }
}

/**
 * Character tag block or folder.
 *
 * Identification rule (v2):
 * - No random ID is generated for blocks or folders.
 * - Top-level block/folder key = `name`
 * - Child block inside a folder key = `folder/name`
 * - Name matching ignores all whitespace (`ImageGenNames.normalize`).
 */
data class ImageTagBlock(
    val name: String,
    val type: ImageBlockType = ImageBlockType.Prompt,
    val text: String = "",
    /** Parent folder name (exact display name), or null if top-level. */
    val folder: String? = null,
    val enabled: Boolean = true,
    /** Legacy id preserved read-only when upgrading an old imagegen.json. */
    val legacyId: String? = null,
) {
    val isFolder: Boolean get() = type == ImageBlockType.Folder
    val isNegative: Boolean get() = type == ImageBlockType.Negative

    /** Canonical path identifier (`name` or `folder/name`). */
    val path: String
        get() = if (folder.isNullOrBlank()) name else "$folder/$name"

    val normalizedPath: String
        get() = ImageGenNames.normalizePath(path)

    val isGenderBlock: Boolean
        get() = !isFolder && folder.isNullOrBlank() && ImageGenNames.normalize(name).startsWith("성별")

    val isLockedBase: Boolean
        get() = ImageGenNames.isLockedBase(this)
}

data class ImageCharacter(
    val id: String,
    val name: String,
    val gender: ImageGender = ImageGender.Girl,
    val pinned: Boolean = false,
    val outfit: String? = null,
    val size: ImageSizeSpec? = null,
    val freePrompt: String = "",
    val freeNegative: String = "",
    val blocks: List<ImageTagBlock> = emptyList(),
) {
    fun topLevelBlocks(): List<ImageTagBlock> = blocks.filter { it.folder.isNullOrBlank() }

    fun childrenOf(folderName: String): List<ImageTagBlock> {
        val key = ImageGenNames.normalize(folderName)
        return blocks.filter { !it.folder.isNullOrBlank() && ImageGenNames.normalize(it.folder) == key }
    }

    fun findBlockByPath(path: String): ImageTagBlock? {
        val target = ImageGenNames.normalizePath(path)
        return blocks.firstOrNull { it.normalizedPath == target }
            ?: blocks.firstOrNull { !it.legacyId.isNullOrBlank() && it.legacyId == path }
    }

    fun allSelectableBlockPaths(): List<String> =
        blocks.filterNot { it.isFolder }.map { it.path }
}

data class ImageSlotPos(
    val mode: String = "auto",
    val col: Int = 0,
    val row: Int = 0,
)

/**
 * Character slot inside an image preset template.
 * Matched by [slotId] (never by array index).
 * Deleting a character keeps the slot as an empty slot (`characterId = null`) while retaining
 * its [gender], [blocks], [prompt], [negative], and [pos].
 */
data class ImagePresetSlot(
    val slotId: String,
    val gender: ImageGender = ImageGender.Girl,
    val characterId: String? = null,
    val blocks: List<String> = emptyList(),
    val prompt: String = "",
    val negative: String = "",
    val pos: ImageSlotPos = ImageSlotPos(),
) {
    val isEmptySlot: Boolean get() = characterId.isNullOrBlank()
}

data class ImagePresetImage(
    val id: String,
    val file: String,
    val selected: Boolean = false,
)

data class ImagePreset(
    val id: String,
    val name: String,
    val imageName: String = name,
    val imageType: String = "asset",
    val note: String = "",
    val size: ImageSizeSpec? = null,
    val assetPrompt: String = "",
    val assetNegative: String = "",
    val chars: List<ImagePresetSlot> = emptyList(),
    val images: List<ImagePresetImage> = emptyList(),
) {
    companion object {
        const val MAX_NOTE_LENGTH = 80
        private val WHITESPACE = Regex("\\s+")

        fun sanitizeNote(raw: String): String =
            raw.replace('\r', ' ').replace('\n', ' ').replace(WHITESPACE, " ").trim().take(MAX_NOTE_LENGTH)
    }
}

data class TemplateSessionSnapshot(
    val templateId: String,
    val templateName: String,
    val characters: List<ImageCharacter> = emptyList(),
    val selectedCharacterId: String? = null,
    val presets: List<ImagePreset> = emptyList(),
)

data class ImageGenDocument(
    val characters: List<ImageCharacter> = emptyList(),
    val selectedCharacterId: String? = null,
    val presets: List<ImagePreset> = emptyList(),
    val previewImage: String? = null,
    val iconGallery: List<String> = emptyList(),
    val templateId: String? = null,
    val templateName: String? = null,
    val templateSessions: Map<String, TemplateSessionSnapshot> = emptyMap(),
    val seedFixed: Boolean = false,
    val lastSeed: Long? = null,
    /** Raw root JSON preserved so unknown keys (style, etc.) are never dropped. */
    val rawRoot: JsonObject = JsonObject(emptyMap()),
) {
    val selectedCharacter: ImageCharacter?
        get() = characters.firstOrNull { it.id == selectedCharacterId } ?: characters.firstOrNull()
}

data class ImageGenProgress(
    val running: Boolean = false,
    val label: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val error: String? = null,
)

object ImageGenNames {
    private val BASE_TOP_NAMES = setOf(
        "헤어스타일", "얼굴", "가슴크기", "상반신(탈의)", "하반신(탈의)",
        "보지", "기타", "배제태그", "삽입전", "삽입후",
    )

    /** Whitespace-insensitive comparison key. */
    fun normalize(name: String): String = name.filterNot { it.isWhitespace() }.lowercase()

    fun normalizePath(path: String): String {
        val parts = path.split("/", limit = 2)
        return if (parts.size == 2) "${normalize(parts[0])}/${normalize(parts[1])}" else normalize(parts[0])
    }

    fun isLockedBase(block: ImageTagBlock): Boolean {
        val n = normalize(block.name)
        if (block.isFolder) return n == "기본의상"
        val parent = block.folder
        if (!parent.isNullOrBlank()) {
            return normalize(parent) == "기본의상" && (n == "상의" || n == "하의" || n == "상반신" || n == "하반신")
        }
        return n.startsWith("성별") || n in BASE_TOP_NAMES
    }

    /**
     * Ensures [desiredName] is unique within [existingNames] (ignoring whitespace).
     * Appends `(1)`, `(2)`, ... if a collision exists while preserving the user's exact text.
     */
    fun uniqueName(desiredName: String, existingNames: Collection<String>): String {
        val base = desiredName.trim().ifEmpty { "블록" }
        val taken = existingNames.map(::normalize).toHashSet()
        if (normalize(base) !in taken) return base
        var suffix = 1
        while (true) {
            val candidate = "$base ($suffix)"
            if (normalize(candidate) !in taken) return candidate
            suffix++
        }
    }

    fun defaultBlocksFor(gender: ImageGender): List<ImageTagBlock> = when (gender) {
        ImageGender.Girl -> listOf(
            ImageTagBlock(name = "성별:여", text = "1girl"),
            ImageTagBlock(name = "헤어스타일"),
            ImageTagBlock(name = "얼굴"),
            ImageTagBlock(name = "가슴크기"),
            ImageTagBlock(name = "상반신(탈의)", enabled = false),
            ImageTagBlock(name = "하반신(탈의)", enabled = false),
            ImageTagBlock(name = "보지", enabled = false),
            ImageTagBlock(name = "기타"),
            ImageTagBlock(name = "배제 태그", type = ImageBlockType.Negative),
            ImageTagBlock(name = "기본의상", type = ImageBlockType.Folder, enabled = true),
            ImageTagBlock(name = "상의", folder = "기본의상", enabled = true),
            ImageTagBlock(name = "하의", folder = "기본의상", enabled = true),
        )
        ImageGender.Boy -> listOf(
            ImageTagBlock(name = "성별:남", text = "1boy"),
            ImageTagBlock(name = "기타"),
            ImageTagBlock(name = "배제 태그", type = ImageBlockType.Negative),
            ImageTagBlock(name = "기본의상", type = ImageBlockType.Folder, enabled = true),
            ImageTagBlock(name = "상의", folder = "기본의상", enabled = true),
            ImageTagBlock(name = "하의", folder = "기본의상", enabled = true),
        )
    }

    fun newCharacter(
        name: String,
        gender: ImageGender,
        takenIds: Collection<String>,
    ): ImageCharacter = ImageCharacter(
        id = CardFields.shortId("c", takenIds),
        name = name.trim().ifEmpty { if (gender == ImageGender.Girl) "캐릭터" else "남자" },
        gender = gender,
        outfit = "기본의상",
        blocks = defaultBlocksFor(gender),
    )

    fun newPresetId(takenIds: Collection<String>): String = CardFields.shortId("p", takenIds)

    fun newSlotId(takenIds: Collection<String>): String = CardFields.shortId("s", takenIds)
}
