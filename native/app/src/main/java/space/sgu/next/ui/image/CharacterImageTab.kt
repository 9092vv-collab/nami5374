package space.sgu.next.ui.image

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import space.sgu.next.data.image.ImageBlockType
import space.sgu.next.data.image.ImageCharacter
import space.sgu.next.data.image.ImageGenNames
import space.sgu.next.data.image.ImageGenRepository
import space.sgu.next.data.image.ImageGender
import space.sgu.next.data.image.ImagePresetSlot
import space.sgu.next.data.image.ImageTagBlock
import space.sgu.next.ui.components.SectionHeader
import space.sgu.next.ui.settings.CardPanel
import space.sgu.next.ui.settings.SelectChip
import space.sgu.next.ui.theme.NamiColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CharacterImageTab(
    characterId: String,
    repository: ImageGenRepository,
) {
    val doc by repository.stateFor(characterId).collectAsState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(characterId) {
        repository.load(characterId)
    }

    var showAddChar by remember { mutableStateOf(false) }
    var menuChar by remember { mutableStateOf<ImageCharacter?>(null) }
    var renameChar by remember { mutableStateOf<ImageCharacter?>(null) }
    var deleteChar by remember { mutableStateOf<ImageCharacter?>(null) }

    var openFolderCharAndName by remember { mutableStateOf<Pair<String, String>?>(null) }
    var editingBlock by remember { mutableStateOf<Pair<String, ImageTagBlock>?>(null) }
    var addingBlockTarget by remember { mutableStateOf<Pair<String, String?>?>(null) }

    var replacingSlot by remember { mutableStateOf<Pair<String, ImagePresetSlot>?>(null) }

    val selectedChar = doc.selectedCharacter

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 48.dp),
    ) {
        item(key = "tag_blocks") {
            TagBlockSection(
                characters = doc.characters,
                selectedId = selectedChar?.id,
                onSelectCharacter = { id -> scope.launch { repository.selectCharacter(characterId, id) } },
                onAddCharacter = { showAddChar = true },
                onTogglePin = { id -> scope.launch { repository.togglePin(characterId, id) } },
                onCharacterMenu = { c -> menuChar = c },
                onToggleBlock = { cid, path -> scope.launch { repository.toggleBlock(characterId, cid, path) } },
                onOpenBlock = { cid, block ->
                    if (block.isFolder) {
                        openFolderCharAndName = cid to block.name
                    } else {
                        editingBlock = cid to block
                    }
                },
                onAddBlock = { cid -> addingBlockTarget = cid to null },
            )
        }

        // Expanded folder panel when a folder tile is clicked
        openFolderCharAndName?.let { (cid, folderName) ->
            val owner = doc.characters.firstOrNull { it.id == cid }
            val folderBlock = owner?.topLevelBlocks()?.firstOrNull {
                it.isFolder && ImageGenNames.normalize(it.name) == ImageGenNames.normalize(folderName)
            }
            if (owner != null && folderBlock != null) {
                item(key = "folder_panel_${owner.id}_${folderBlock.name}") {
                    val children = owner.childrenOf(folderBlock.name)
                    Spacer(Modifier.height(10.dp))
                    CardPanel {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Folder, contentDescription = null, tint = NamiColors.Ink, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "폴더: ${folderBlock.name} (${children.size}개)",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = NamiColors.Ink,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { editingBlock = owner.id to folderBlock }) {
                                Text("폴더 설정", color = NamiColors.Ink)
                            }
                            TextButton(onClick = { openFolderCharAndName = null }) {
                                Text("접기", color = NamiColors.Sub)
                            }
                        }
                        if (children.isEmpty()) {
                            Text(
                                text = "폴더 안에 블록이 없어요. 아래 '+ 폴더에 블록 추가'를 눌러 추가하세요.",
                                style = MaterialTheme.typography.bodySmall,
                                color = NamiColors.Sub,
                            )
                        } else {
                            val rows = remember(children) { (children + listOf<ImageTagBlock?>(null)).chunked(3) }
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                rows.forEach { row ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        row.forEach { child ->
                                            Box(Modifier.weight(1f)) {
                                                if (child == null) {
                                                    AddBlockTile(
                                                        label = "추가",
                                                        onAdd = { addingBlockTarget = owner.id to folderBlock.name },
                                                    )
                                                } else {
                                                    BlockTile(
                                                        block = child,
                                                        genderChip = null,
                                                        childCount = 0,
                                                        onToggle = {
                                                            scope.launch { repository.toggleBlock(characterId, owner.id, child.path) }
                                                        },
                                                        onOpen = { editingBlock = owner.id to child },
                                                    )
                                                }
                                            }
                                        }
                                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                        if (children.isEmpty()) {
                            OutlinedButton(onClick = { addingBlockTarget = owner.id to folderBlock.name }) {
                                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("폴더에 블록 추가", color = NamiColors.Ink)
                            }
                        }
                    }
                }
            }
        }

        if (doc.presets.isNotEmpty()) {
            item(key = "sec_presets") { SectionHeader("프리셋 템플릿 (${doc.presets.size}개)") }
            items(doc.presets, key = { it.id }) { preset ->
                val shape = RoundedCornerShape(16.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(shape)
                        .background(NamiColors.Card)
                        .border(1.dp, NamiColors.Line, shape)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = preset.name.ifBlank { "(이름 없음)" },
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = NamiColors.Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${preset.id} · 자리 ${preset.chars.size}개 · 이미지 ${preset.images.size}개",
                                style = MaterialTheme.typography.bodySmall,
                                color = NamiColors.Sub,
                            )
                        }
                    }
                    preset.chars.forEach { slot ->
                        val linked = slot.characterId?.let { id -> doc.characters.firstOrNull { it.id == id } }
                        HorizontalDivider(color = NamiColors.Line)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (linked != null) {
                                        "${linked.name} (${linked.id} · ${slot.gender.wireValue})"
                                    } else {
                                        "빈 자리 (${slot.slotId} · ${slot.gender.wireValue})"
                                    },
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = if (linked != null) NamiColors.Ink else NamiColors.Danger,
                                )
                                Text(
                                    text = "블록 ${slot.blocks.size}개" + if (slot.prompt.isNotBlank()) " · ${slot.prompt.take(40)}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NamiColors.Sub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { replacingSlot = preset.id to slot }) {
                                Icon(Icons.Outlined.SwapHoriz, contentDescription = "캐릭터 교체", tint = NamiColors.Ink)
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- Add Character Dialog ----
    if (showAddChar) {
        var nameInput by remember { mutableStateOf("") }
        var gender by remember { mutableStateOf(ImageGender.Girl) }
        AlertDialog(
            onDismissRequest = { showAddChar = false },
            containerColor = NamiColors.Card,
            title = { Text("이미지 캐릭터 추가") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("캐릭터 이름") },
                        placeholder = { Text(if (gender == ImageGender.Girl) "캐릭터 ${doc.characters.size + 1}" else "남자") },
                        singleLine = true,
                        colors = imageFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("성별 (기본 블록 구성 결정)", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SelectChip(label = "여 (girl)", selected = gender == ImageGender.Girl, onClick = { gender = ImageGender.Girl })
                        SelectChip(label = "남 (boy)", selected = gender == ImageGender.Boy, onClick = { gender = ImageGender.Boy })
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val finalName = nameInput.trim().ifEmpty {
                            if (gender == ImageGender.Girl) "캐릭터 ${doc.characters.size + 1}" else "남자"
                        }
                        showAddChar = false
                        scope.launch { repository.addCharacter(characterId, finalName, gender) }
                    },
                ) { Text("추가", color = NamiColors.Ink) }
            },
            dismissButton = {
                TextButton(onClick = { showAddChar = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }

    // ---- Character Menu Dialog ----
    menuChar?.let { target ->
        AlertDialog(
            onDismissRequest = { menuChar = null },
            containerColor = NamiColors.Card,
            title = { Text("${target.name} (${target.id})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = { menuChar = null; renameChar = target },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("이름 변경", color = NamiColors.Ink) }
                    TextButton(
                        onClick = { menuChar = null; deleteChar = target },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("캐릭터 삭제 (프리셋 자리는 빈 자리로 유지)", color = NamiColors.Danger) }
                }
            },
            confirmButton = {
                TextButton(onClick = { menuChar = null }) { Text("닫기", color = NamiColors.Sub) }
            },
        )
    }

    renameChar?.let { target ->
        var input by remember(target) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameChar = null },
            containerColor = NamiColors.Card,
            title = { Text("캐릭터 이름 변경") },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    colors = imageFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = input.isNotBlank(),
                    onClick = {
                        val next = input.trim()
                        renameChar = null
                        scope.launch { repository.renameCharacter(characterId, target.id, next) }
                    },
                ) { Text("저장", color = NamiColors.Ink) }
            },
            dismissButton = {
                TextButton(onClick = { renameChar = null }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }

    deleteChar?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteChar = null },
            containerColor = NamiColors.Card,
            title = { Text("이미지 캐릭터 삭제") },
            text = {
                Text("'${target.name}' (${target.id}) 캐릭터를 삭제할까요?\n프리셋에서 이 캐릭터를 쓰던 자리는 지워지지 않고 '빈 자리'로 유지됩니다.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = target.id
                        deleteChar = null
                        if (openFolderCharAndName?.first == id) openFolderCharAndName = null
                        scope.launch { repository.deleteCharacter(characterId, id) }
                    },
                ) { Text("삭제", color = NamiColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { deleteChar = null }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }

    // ---- Add Block / Folder Dialog ----
    addingBlockTarget?.let { (cid, parentFolder) ->
        var nameInput by remember { mutableStateOf("") }
        var textInput by remember { mutableStateOf("") }
        var blockType by remember { mutableStateOf(ImageBlockType.Prompt) }
        AlertDialog(
            onDismissRequest = { addingBlockTarget = null },
            containerColor = NamiColors.Card,
            title = { Text(if (parentFolder == null) "블록 · 폴더 추가" else "'$parentFolder' 폴더에 블록 추가") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("이름 (곧 ID로 사용)") },
                        placeholder = { Text(if (blockType == ImageBlockType.Folder) "예: 교복" else "예: 안경") },
                        singleLine = true,
                        colors = imageFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SelectChip(label = "태그", selected = blockType == ImageBlockType.Prompt, onClick = { blockType = ImageBlockType.Prompt })
                        SelectChip(label = "배제 태그", selected = blockType == ImageBlockType.Negative, onClick = { blockType = ImageBlockType.Negative })
                        if (parentFolder == null) {
                            SelectChip(label = "폴더", selected = blockType == ImageBlockType.Folder, onClick = { blockType = ImageBlockType.Folder })
                        }
                    }
                    if (blockType != ImageBlockType.Folder) {
                        OutlinedTextField(
                            value = textInput,
                            onValueChange = { textInput = it },
                            label = { Text("태그 내용") },
                            minLines = 3,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            colors = imageFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = nameInput.isNotBlank(),
                    onClick = {
                        val n = nameInput.trim()
                        val t = textInput
                        val tp = blockType
                        addingBlockTarget = null
                        scope.launch {
                            repository.addBlock(
                                characterId = characterId,
                                imageCharId = cid,
                                name = n,
                                type = tp,
                                text = t,
                                folderName = parentFolder,
                            )
                        }
                    },
                ) { Text("추가", color = NamiColors.Ink) }
            },
            dismissButton = {
                TextButton(onClick = { addingBlockTarget = null }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }

    // ---- Edit Block / Folder Dialog ----
    editingBlock?.let { (cid, block) ->
        val owner = doc.characters.firstOrNull { it.id == cid }
        val locked = block.isLockedBase
        var nameInput by remember(block) { mutableStateOf(block.name) }
        var textInput by remember(block) { mutableStateOf(block.text) }
        var typeInput by remember(block) { mutableStateOf(block.type) }
        var folderInput by remember(block) { mutableStateOf(block.folder) }
        val folders = remember(owner) { owner?.topLevelBlocks()?.filter { it.isFolder }?.map { it.name }.orEmpty() }

        AlertDialog(
            onDismissRequest = { editingBlock = null },
            containerColor = NamiColors.Card,
            title = { Text(block.path) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        enabled = !locked,
                        label = { Text(if (locked) "이름 (기본 블록 잠금)" else "이름") },
                        singleLine = true,
                        colors = imageFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!block.isFolder && !locked) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SelectChip(label = "태그", selected = typeInput == ImageBlockType.Prompt, onClick = { typeInput = ImageBlockType.Prompt })
                            SelectChip(label = "배제 태그", selected = typeInput == ImageBlockType.Negative, onClick = { typeInput = ImageBlockType.Negative })
                        }
                        if (folders.isNotEmpty()) {
                            Text("폴더 위치", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                SelectChip(label = "바깥", selected = folderInput == null, onClick = { folderInput = null })
                                folders.forEach { f ->
                                    SelectChip(label = f, selected = folderInput == f, onClick = { folderInput = f })
                                }
                            }
                        }
                    }
                    if (!block.isFolder) {
                        OutlinedTextField(
                            value = textInput,
                            onValueChange = { textInput = it },
                            label = { Text("태그 내용") },
                            minLines = 4,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            colors = imageFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        editingBlock = null
                        scope.launch {
                            repository.updateBlock(
                                characterId = characterId,
                                imageCharId = cid,
                                oldPath = block.path,
                                newName = nameInput,
                                newType = typeInput,
                                newText = textInput,
                                newFolder = folderInput,
                            )
                            if (block.isFolder && openFolderCharAndName?.first == cid) {
                                openFolderCharAndName = cid to nameInput.trim().ifEmpty { block.name }
                            }
                        }
                    },
                ) { Text("저장", color = NamiColors.Ink) }
            },
            dismissButton = {
                Row {
                    if (!locked) {
                        TextButton(
                            onClick = {
                                editingBlock = null
                                if (block.isFolder && openFolderCharAndName?.first == cid) {
                                    openFolderCharAndName = null
                                }
                                scope.launch { repository.deleteBlock(characterId, cid, block.path) }
                            },
                        ) {
                            Icon(Icons.Outlined.Delete, contentDescription = null, tint = NamiColors.Danger, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("삭제", color = NamiColors.Danger)
                        }
                    }
                    TextButton(onClick = { editingBlock = null }) { Text("닫기", color = NamiColors.Sub) }
                }
            },
        )
    }

    // ---- Replace Slot Character (Same Gender Only) Dialog ----
    replacingSlot?.let { (presetId, slot) ->
        val sameGenderChars = doc.characters.filter { it.gender == slot.gender }
        AlertDialog(
            onDismissRequest = { replacingSlot = null },
            containerColor = NamiColors.Card,
            title = { Text("자리 캐릭터 교체 (${slot.gender.wireValue})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "같은 성별(${slot.gender.wireValue}) 캐릭터로 교체하면 배치해 둔 블록·위치·지정 프롬프트가 그대로 유지됩니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NamiColors.Sub,
                    )
                    TextButton(
                        onClick = {
                            replacingSlot = null
                            scope.launch { repository.replacePresetSlotCharacter(characterId, presetId, slot.slotId, null) }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("빈 자리로 비워 두기", color = NamiColors.Sub) }
                    sameGenderChars.forEach { c ->
                        TextButton(
                            onClick = {
                                replacingSlot = null
                                scope.launch { repository.replacePresetSlotCharacter(characterId, presetId, slot.slotId, c.id) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "${c.name} (${c.id})" + if (c.id == slot.characterId) " · 현재" else "",
                                color = NamiColors.Ink,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { replacingSlot = null }) { Text("닫기", color = NamiColors.Sub) }
            },
        )
    }
}

@Composable
private fun imageFieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedContainerColor = NamiColors.Card,
    focusedContainerColor = NamiColors.Card,
    unfocusedBorderColor = NamiColors.Line,
    focusedBorderColor = NamiColors.Ink,
)
