package space.sgu.next.data.reference

enum class ReferenceKind(val wireValue: String, val label: String) {
    Text("text", "텍스트"),
    Persona("persona", "페르소나"),
    Image("image", "이미지"),
    File("file", "파일");

    companion object {
        fun fromWire(value: String): ReferenceKind =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: File
    }
}

enum class ReferenceActivation(val wireValue: String, val label: String) {
    Always("always", "상시"),
    Sub("sub", "메인 판단"),
    Keyword("keyword", "키워드"),
    Off("off", "비활성화");

    companion object {
        fun fromWire(value: String): ReferenceActivation =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: Off
    }
}

data class ReferenceFolder(
    val id: String,
    val name: String,
)

data class ReferenceItem(
    val id: String,
    val name: String,
    val kind: ReferenceKind,
    val activation: ReferenceActivation,
    val folderId: String?,
    val note: String,
    val ext: String,
    val createdAt: Long,
)

data class DuplicateSummary(
    val duplicateFolderCount: Int = 0,
    val duplicateItemCount: Int = 0,
) {
    val total: Int get() = duplicateFolderCount + duplicateItemCount
    val hasDuplicates: Boolean get() = total > 0
}

data class ReferenceLibraryState(
    val loading: Boolean = true,
    val items: List<ReferenceItem> = emptyList(),
    val folders: List<ReferenceFolder> = emptyList(),
    val duplicates: DuplicateSummary = DuplicateSummary(),
)
