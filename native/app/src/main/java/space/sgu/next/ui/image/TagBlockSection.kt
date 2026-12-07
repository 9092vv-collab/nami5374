package space.sgu.next.ui.image

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import space.sgu.next.data.image.ImageCharacter
import space.sgu.next.data.image.ImageTagBlock
import space.sgu.next.ui.theme.NamiColors

private val TileShape = RoundedCornerShape(18.dp)
private val PillShape = RoundedCornerShape(50)
private val CheckShape = RoundedCornerShape(8.dp)

/**
 * Character selector strip + 3-column tag block / folder grid bound directly to [ImageCharacter].
 */
@Composable
fun TagBlockSection(
    characters: List<ImageCharacter>,
    selectedId: String?,
    onSelectCharacter: (String) -> Unit,
    onAddCharacter: () -> Unit,
    onTogglePin: (String) -> Unit,
    onCharacterMenu: (ImageCharacter) -> Unit,
    onToggleBlock: (charId: String, blockPath: String) -> Unit,
    onOpenBlock: (charId: String, block: ImageTagBlock) -> Unit,
    onAddBlock: (charId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val current = remember(characters, selectedId) {
        characters.firstOrNull { it.id == selectedId } ?: characters.firstOrNull()
    }

    Column(modifier.fillMaxWidth()) {
        CharacterPillRow(
            characters = characters,
            selectedId = current?.id,
            onSelect = onSelectCharacter,
            onAdd = onAddCharacter,
        )
        if (current == null) {
            Text(
                text = "이미지 캐릭터가 없어요. 오른쪽 + 버튼을 눌러 캐릭터를 추가하세요.",
                style = MaterialTheme.typography.bodyMedium,
                color = NamiColors.Sub,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            )
            return@Column
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = current.name.ifBlank { "(이름 없음)" },
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = NamiColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${current.id} · ${current.gender.wireValue}",
                    style = MaterialTheme.typography.labelSmall,
                    color = NamiColors.Sub,
                )
            }
            IconButton(onClick = { onTogglePin(current.id) }) {
                Icon(
                    imageVector = if (current.pinned) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    contentDescription = if (current.pinned) "템플릿 고정 해제" else "템플릿에 고정",
                    tint = if (current.pinned) NamiColors.Accent else NamiColors.Sub,
                )
            }
            IconButton(onClick = { onCharacterMenu(current) }) {
                Icon(Icons.Outlined.MoreVert, contentDescription = "캐릭터 메뉴", tint = NamiColors.Ink)
            }
        }

        Spacer(Modifier.height(8.dp))

        val topRows = remember(current.blocks) {
            val top = current.topLevelBlocks()
            val ordered = top.filterNot { it.isFolder } + top.filter { it.isFolder }
            (ordered + listOf<ImageTagBlock?>(null)).chunked(3)
        }
        val childCounts = remember(current.blocks) {
            current.blocks
                .filter { !it.folder.isNullOrBlank() }
                .groupingBy { space.sgu.next.data.image.ImageGenNames.normalize(it.folder.orEmpty()) }
                .eachCount()
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            topRows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { block ->
                        Box(Modifier.weight(1f)) {
                            if (block == null) {
                                AddBlockTile(onAdd = { onAddBlock(current.id) })
                            } else {
                                val count = if (block.isFolder) {
                                    childCounts[space.sgu.next.data.image.ImageGenNames.normalize(block.name)] ?: 0
                                } else {
                                    0
                                }
                                BlockTile(
                                    block = block,
                                    genderChip = if (block.isGenderBlock) current.gender.wireValue else null,
                                    childCount = count,
                                    onToggle = { onToggleBlock(current.id, block.path) },
                                    onOpen = { onOpenBlock(current.id, block) },
                                )
                            }
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun CharacterPillRow(
    characters: List<ImageCharacter>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    onAdd: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 4.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            characters.forEach { c ->
                val selected = c.id == selectedId
                Box(
                    modifier = Modifier
                        .clip(PillShape)
                        .background(if (selected) NamiColors.Ink else Color.Transparent)
                        .clickable { onSelect(c.id) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = (if (c.pinned) "★ " else "") + c.name.ifBlank { "(이름 없음)" },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) NamiColors.Card else NamiColors.Sub,
                        maxLines = 1,
                    )
                }
            }
        }
        IconButton(onClick = onAdd) {
            Icon(Icons.Outlined.Add, contentDescription = "캐릭터 추가", tint = NamiColors.Ink)
        }
    }
}

@Composable
internal fun BlockTile(
    block: ImageTagBlock,
    genderChip: String?,
    childCount: Int,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
) {
    val dimmed = block.isNegative || !block.enabled
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(76.dp)
            .alpha(if (dimmed) 0.5f else 1f)
            .clip(TileShape)
            .background(if (block.isFolder) NamiColors.SurfaceMuted else NamiColors.Card)
            .border(1.dp, NamiColors.Line, TileShape)
            .clickable(onClick = onOpen)
            .padding(start = 6.dp, end = 10.dp, top = 4.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CheckShape)
                    .clickable(onClick = onToggle),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (block.enabled) Icons.Filled.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                    contentDescription = if (block.enabled) "끄기" else "켜기",
                    tint = NamiColors.Ink,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            when {
                genderChip != null -> Text(
                    text = genderChip,
                    style = MaterialTheme.typography.labelMedium,
                    color = NamiColors.Ink,
                    modifier = Modifier
                        .clip(PillShape)
                        .background(NamiColors.AccentSoft)
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                )
                block.isFolder -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Folder, contentDescription = null, tint = NamiColors.Sub, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("$childCount", style = MaterialTheme.typography.labelMedium, color = NamiColors.Sub)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Text(
            text = block.name.ifBlank { "(이름 없음)" },
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (block.isFolder && !block.enabled) NamiColors.Sub else NamiColors.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

@Composable
internal fun AddBlockTile(onAdd: () -> Unit, label: String = "블록") {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(76.dp)
            .clip(TileShape)
            .border(1.dp, NamiColors.Line, TileShape)
            .clickable(onClick = onAdd),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Add, contentDescription = null, tint = NamiColors.Sub, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
        }
    }
}
