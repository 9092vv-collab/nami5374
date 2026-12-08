package space.sgu.next.data.character

import java.io.File

/** Typed summary of a stored character card under files/characters/<id>/. */
data class CharacterSummary(
    val id: String,
    val name: String,
    val creator: String,
    val folder: String?,
    val updatedAt: Long,
    val tagline: String,
    val iconFile: File?,
    val iconStamp: Long = 0L,
)

data class CharacterLibraryState(
    val loading: Boolean = true,
    val items: List<CharacterSummary> = emptyList(),
    val folders: List<String> = emptyList(),
)
