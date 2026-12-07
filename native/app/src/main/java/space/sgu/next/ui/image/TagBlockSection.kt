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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import space.sgu.next.ui.theme.NamiColors

/**
 * 이미지 탭 · 캐릭터 태그 블록 UI (화면만).
 * 데이터(imagegen.json) 읽기·저장은 아직 연결하지 않음: 호출하는 쪽이 [TagBlockUi] 목록과 콜백을 넘김.
 */
data class TagBlockUi(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val isFolder: Boolean = false,
    /** 폴더면 안의 블록 수. */
    val childCount: Int = 0,
    /** 성별 블록이면 "girl" / "boy", 아니면 null. */
    val genderChip: String? = null,
    /** 기본 블록(이름·삭제 잠금). */
    val locked: Boolean = false,
    /** 배제 태그처럼 흐리게 보이는 블록. */
    val dimmed: Boolean = false,
)

data class TagCharacterUi(
    val id: String,
    val name: String,
    val pinned: Boolean = false,
    val blocks: List<TagBlockUi> = emptyList(),
)

/** 캐릭터 고르기 줄 + 선택한 캐릭터의 블록 그리드. */
@Composable
fun TagBlockSection(
    characters: List<TagCharacterUi>,
    selectedId: String?,
    onSelectCharacter: (String) -> Unit,
    onAddCharacter: () -> Unit,
    onTogglePin: (String) -> Unit,
    onCharacterMenu: (String) -> Unit,
    onToggleBlock: (charId: String, blockId: String) -> Unit,
    onOpenBlock: (charId: String, blockId: String) -> Unit,
    onAddBlock: (charId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val current = characters.firstOrNull { it.id == selectedId } ?: characters.firstOrNull()
    Column(modifier.fillMaxWidth()) {
        CharacterPillRow(characters, current?.id, onSelectCharacter, onAddCharacter)
        if (current == null) {
            Text(
                "이미지 캐릭터가 없어요. + 를 눌러 추가하세요.",
                style = MaterialTheme.typography.bodyMedium,
                color = NamiColors.Sub,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
            return@Column
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                current.name.ifBlank { "(이름 없음)" },
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = { onTogglePin(current.id) }) {
                Icon(
                    if (current.pinned) Icons.Filled.Star else Icons.Outlined.StarBorder,
                    contentDescription = if (current.pinned) "템플릿 고정 해제" else "템플릿에 고정",
                    tint = if (current.pinned) NamiColors.Accent else NamiColors.Sub,
                )
            }
            IconButton(onClick = { onCharacterMenu(current.id) }) {
                Icon(Icons.Outlined.MoreVert, contentDescription = "캐릭터 메뉴", tint = NamiColors.Ink)
            }
        }
        Spacer(Modifier.height(6.dp))
        BlockGrid(
            blocks = current.blocks,
            onToggle = { onToggleBlock(current.id, it) },
            onOpen = { onOpenBlock(current.id, it) },
            onAdd = { onAddBlock(current.id) },
        )
    }
}

@Composable
private fun CharacterPillRow(
    characters: List<TagCharacterUi>,
    selectedId: String?,
    onSelect: (String) -> Unit,
    onAdd: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            characters.forEach { c ->
                val on = c.id == selectedId
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (on) NamiColors.Ink else androidx.compose.ui.graphics.Color.Transparent)
                        .clickable { onSelect(c.id) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        (if (c.pinned) "★ " else "") + c.name.ifBlank { "(이름 없음)" },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (on) NamiColors.Card else NamiColors.Sub,
                        maxLines = 1,
                    )
                }
            }
        }
        IconButton(onClick = onAdd) { Icon(Icons.Outlined.Add, contentDescription = "캐릭터 추가", tint = NamiColors.Ink) }
    }
}

/** 3열 블록 그리드: 일반 블록 → 폴더 → [+ 블록]. */
@Composable
private fun BlockGrid(
    blocks: List<TagBlockUi>,
    onToggle: (String) -> Unit,
    onOpen: (String) -> Unit,
    onAdd: () -> Unit,
) {
    val ordered = blocks.filterNot { it.isFolder } + blocks.filter { it.isFolder }
    val cells: List<TagBlockUi?> = ordered + listOf(null)   // null = 추가 칸
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        cells.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { b ->
                    Box(Modifier.weight(1f)) {
                        if (b == null) AddBlockTile(onAdd) else BlockTile(b, { onToggle(b.id) }, { onOpen(b.id) })
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun BlockTile(block: TagBlockUi, onToggle: () -> Unit, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .height(76.dp)
            .alpha(if (block.dimmed) 0.45f else 1f)
            .clip(shape)
            .background(if (block.isFolder) NamiColors.SurfaceMuted else NamiColors.Card)
            .border(1.dp, NamiColors.Line, shape)
            .clickable(onClick = onOpen)
            .padding(start = 6.dp, end = 10.dp, top = 4.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onToggle),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (block.enabled) Icons.Filled.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                    contentDescription = if (block.enabled) "끄기" else "켜기",
                    tint = NamiColors.Ink,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            when {
                block.genderChip != null -> Text(
                    block.genderChip,
                    style = MaterialTheme.typography.labelMedium,
                    color = NamiColors.Ink,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(NamiColors.AccentSoft)
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                )
                block.isFolder -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Folder, contentDescription = null, tint = NamiColors.Sub, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("${block.childCount}", style = MaterialTheme.typography.labelMedium, color = NamiColors.Sub)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Text(
            block.name.ifBlank { "(이름 없음)" },
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (block.isFolder && !block.enabled) NamiColors.Sub else NamiColors.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

@Composable
private fun AddBlockTile(onAdd: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        Modifier.fillMaxWidth().height(76.dp).clip(shape)
            .border(1.dp, NamiColors.Line, shape)
            .clickable(onClick = onAdd),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Add, contentDescription = null, tint = NamiColors.Sub, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("블록", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
        }
    }
}

/** 미리보기용 기본 캐릭터 구성 (새 캐릭터가 처음 갖는 블록 배치와 같음). */
fun previewTagCharacters(): List<TagCharacterUi> = listOf(
    TagCharacterUi(
        id = "preview-girl",
        name = "캐릭터 1",
        blocks = listOf(
            TagBlockUi("g", "성별:여", genderChip = "girl", locked = true),
            TagBlockUi("hair", "헤어스타일", locked = true),
            TagBlockUi("face", "얼굴", locked = true),
            TagBlockUi("chest", "가슴크기", locked = true),
            TagBlockUi("top", "상반신(탈의)", locked = true),
            TagBlockUi("bottom", "하반신(탈의)", locked = true),
            TagBlockUi("p", "보지", locked = true),
            TagBlockUi("etc", "기타", locked = true),
            TagBlockUi("ex", "배제 태그", locked = true, dimmed = true),
            TagBlockUi("outfit", "기본의상", isFolder = true, childCount = 2, locked = true),
        ),
    ),
    TagCharacterUi(
        id = "preview-boy",
        name = "남자",
        blocks = listOf(
            TagBlockUi("g", "성별:남", genderChip = "boy", locked = true),
            TagBlockUi("etc", "기타", locked = true),
            TagBlockUi("outfit", "기본의상", isFolder = true, childCount = 0, locked = true),
        ),
    ),
)
