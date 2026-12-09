package space.sgu.next.ui.image

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import space.sgu.next.data.image.ImageBlockType
import space.sgu.next.data.image.ImageCharacter
import space.sgu.next.data.image.ImageGenNames
import space.sgu.next.data.image.ImageGenRepository
import space.sgu.next.data.image.ImageGender
import space.sgu.next.data.image.ImageTagBlock
import space.sgu.next.data.image.ImageTemplateRepository
import space.sgu.next.data.image.SavedImageCharacter
import space.sgu.next.data.image.SavedImageCharacterRepository
import space.sgu.next.data.style.ArtStyleRepository
import space.sgu.next.ui.settings.CardPanel
import space.sgu.next.ui.settings.SelectChip
import space.sgu.next.ui.theme.NamiColors

private enum class ImageSubTab(val label: String) {
    Basic("기본"),
    Presets("프리셋"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CharacterImageTab(
    characterId: String,
    repository: ImageGenRepository,
    templateRepository: ImageTemplateRepository,
    savedCharacterRepository: SavedImageCharacterRepository,
    artStyleRepository: ArtStyleRepository,
) {
    val doc by repository.stateFor(characterId).collectAsState()
    val progress by repository.progressFor(characterId).collectAsState()
    val savedChars by savedCharacterRepository.items.collectAsState()
    val currentStyle by artStyleRepository.currentStyle.collectAsState()
    val isV5Medium = currentStyle.isV5Medium
    val scope = rememberCoroutineScope()

    LaunchedEffect(characterId) {
        repository.load(characterId)
        savedCharacterRepository.refresh()
    }

    var subTab by rememberSaveable(characterId) { mutableStateOf(ImageSubTab.Basic) }

    var showAddChar by remember { mutableStateOf(false) }
    var menuChar by remember { mutableStateOf<ImageCharacter?>(null) }
    var renameChar by remember { mutableStateOf<ImageCharacter?>(null) }
    var deleteChar by remember { mutableStateOf<ImageCharacter?>(null) }

    // Saved characters library & load mode
    var showSavedCharsDialog by remember { mutableStateOf(false) }
    var loadTargetChar by remember { mutableStateOf<ImageCharacter?>(null) }
    var loadChoiceSaved by remember { mutableStateOf<SavedImageCharacter?>(null) }

    var openFolderCharAndName by remember { mutableStateOf<Pair<String, String>?>(null) }
    var editingBlock by remember { mutableStateOf<Pair<String, ImageTagBlock>?>(null) }
    var addingBlockTarget by remember { mutableStateOf<Pair<String, String?>?>(null) }

    var showFullscreenPreview by remember { mutableStateOf(false) }
    var noticeText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(noticeText) {
        if (noticeText != null) {
            delay(2200)
            noticeText = null
        }
    }

    // Strict one-step ESC / Back navigation: close dialogs/overlays/folder/sub-tab one at a time
    // before letting ESC bubble up to CharacterEditorScreen (which switches to Workshop).
    val hasInnerOverlay = showFullscreenPreview ||
        editingBlock != null ||
        addingBlockTarget != null ||
        loadChoiceSaved != null ||
        showSavedCharsDialog ||
        showAddChar ||
        menuChar != null ||
        renameChar != null ||
        deleteChar != null ||
        openFolderCharAndName != null ||
        subTab != ImageSubTab.Basic

    BackHandler(enabled = hasInnerOverlay) {
        when {
            showFullscreenPreview -> showFullscreenPreview = false
            editingBlock != null -> editingBlock = null
            addingBlockTarget != null -> addingBlockTarget = null
            loadChoiceSaved != null -> loadChoiceSaved = null
            showSavedCharsDialog -> {
                showSavedCharsDialog = false
                loadTargetChar = null
            }
            showAddChar -> showAddChar = false
            menuChar != null -> menuChar = null
            renameChar != null -> renameChar = null
            deleteChar != null -> deleteChar = null
            openFolderCharAndName != null -> openFolderCharAndName = null
            subTab != ImageSubTab.Basic -> subTab = ImageSubTab.Basic
        }
    }

    val selectedChar = doc.selectedCharacter

    Column(modifier = Modifier.fillMaxSize()) {
        // Sub-tab switcher: 기본 | 프리셋
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ImageSubTab.entries.forEach { tab ->
                val selected = subTab == tab
                val shape = RoundedCornerShape(50)
                Box(
                    modifier = Modifier
                        .clip(shape)
                        .background(if (selected) NamiColors.Ink else NamiColors.Pill)
                        .clickable { subTab = tab }
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tab.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) NamiColors.Card else NamiColors.Sub,
                    )
                }
            }
            if (noticeText != null) {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = noticeText!!,
                    style = MaterialTheme.typography.labelMedium,
                    color = NamiColors.Accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (subTab == ImageSubTab.Presets) {
            ImagePresetsScreen(
                characterId = characterId,
                doc = doc,
                progress = progress,
                isV5Medium = isV5Medium,
                repository = repository,
                templateRepository = templateRepository,
                artStyle = currentStyle,
            )
            return
        }

        // ---- 기본 화면: 캐릭터 선택 + 태그블록 + 이미지 뷰어/생성/등록 + 자유프롬프트 2창 ----
        val previewFile = doc.previewImage?.let { repository.imageFile(characterId, it) }?.takeIf { it.exists() }
        val previewBmp = rememberDiskImageBitmap(previewFile)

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

            // Progress banner (if generating or error)
            item(key = "gen_progress") {
                GenerationProgressBanner(
                    progress = progress,
                    onCancel = { repository.cancelGeneration(characterId) },
                )
            }

            // Image Viewer (compact, click to enlarge) + 생성 + 등록
            item(key = "viewer_and_actions") {
                Spacer(Modifier.height(10.dp))
                CardPanel {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        val thumbShape = RoundedCornerShape(12.dp)
                        Box(
                            modifier = Modifier
                                .size(width = 132.dp, height = 193.dp)
                                .clip(thumbShape)
                                .background(NamiColors.SurfaceMuted)
                                .border(1.dp, NamiColors.Line, thumbShape)
                                .clickable(enabled = previewFile != null) { showFullscreenPreview = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (previewBmp != null) {
                                Image(
                                    bitmap = previewBmp,
                                    contentDescription = "생성된 이미지 미리보기",
                                    contentScale = ContentScale.Crop,
                                    alignment = Alignment.TopCenter,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        imageVector = Icons.Outlined.Image,
                                        contentDescription = null,
                                        tint = NamiColors.Sub.copy(alpha = 0.55f),
                                        modifier = Modifier.size(26.dp),
                                    )
                                    Text("미리보기", style = MaterialTheme.typography.labelSmall, color = NamiColors.Sub)
                                }
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = if (previewFile != null) "이미지를 누르면 크게 볼 수 있어요" else "아이콘 · 테스트 이미지 생성",
                                style = MaterialTheme.typography.bodySmall,
                                color = NamiColors.Sub,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    enabled = selectedChar != null && !progress.running,
                                    onClick = {
                                        selectedChar?.let { repository.generateFreeImage(characterId, it.id) }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = NamiColors.Card),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (progress.running) "생성 중..." else "생성")
                                }
                                OutlinedButton(
                                    enabled = previewFile != null,
                                    onClick = {
                                        scope.launch {
                                            val ok = repository.registerPreviewAsIcon(characterId)
                                            noticeText = if (ok) "아이콘 목록에 등록했어요" else "등록할 이미지가 없어요."
                                        }
                                    },
                                ) {
                                    Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("등록", color = NamiColors.Ink)
                                }
                            }
                            if (doc.iconGallery.isNotEmpty()) {
                                Text(
                                    text = "등록된 아이콘 후보 ${doc.iconGallery.size}장 (캐릭터 탭에서 선택)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NamiColors.Sub,
                                )
                            }
                        }
                    }
                }
            }

            // 자유프롬프트 (긍정 / 네거티브 2창)
            if (selectedChar != null) {
                item(key = "free_prompt_${selectedChar.id}") {
                    var freePos by remember(selectedChar.id, selectedChar.freePrompt) { mutableStateOf(selectedChar.freePrompt) }
                    var freeNeg by remember(selectedChar.id, selectedChar.freeNegative) { mutableStateOf(selectedChar.freeNegative) }

                    Spacer(Modifier.height(10.dp))
                    CardPanel {
                        Text(
                            text = "자유프롬프트 (배경 · 구도 · 행동)",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = NamiColors.Ink,
                        )
                        OutlinedTextField(
                            value = freePos,
                            onValueChange = {
                                freePos = it
                                scope.launch { repository.updateFreePrompt(characterId, selectedChar.id, freePrompt = it) }
                            },
                            label = { Text("긍정 프롬프트") },
                            placeholder = { Text("portrait, upper body, looking at viewer, soft lighting...") },
                            minLines = 3,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            colors = imageFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = freeNeg,
                            onValueChange = {
                                freeNeg = it
                                scope.launch { repository.updateFreePrompt(characterId, selectedChar.id, freeNegative = it) }
                            },
                            enabled = !isV5Medium,
                            label = { Text(if (isV5Medium) "네거티브 프롬프트 (V5M 미적용)" else "네거티브 프롬프트") },
                            placeholder = { Text("제외할 요소 입력") },
                            minLines = 2,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            colors = imageFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        if (showFullscreenPreview && previewFile != null) {
            FullscreenImageDialog(
                file = previewFile,
                caption = selectedChar?.name,
                artStyle = currentStyle,
                onDismiss = { showFullscreenPreview = false },
            )
        }
    }

    // ---- Add Character Dialog (with 저장된 캐릭터 보기) ----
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
                    OutlinedButton(
                        onClick = {
                            showAddChar = false
                            loadTargetChar = selectedChar
                            showSavedCharsDialog = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.Bookmarks, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("저장된 캐릭터 보기 (${savedChars.size}명)", color = NamiColors.Ink)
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

    // ---- Character Menu Dialog (캐릭터 저장 / 불러오기 / 이름 변경 / 캐릭터 삭제) ----
    menuChar?.let { target ->
        AlertDialog(
            onDismissRequest = { menuChar = null },
            containerColor = NamiColors.Card,
            title = { Text("${target.name} (${target.id})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            menuChar = null
                            scope.launch {
                                savedCharacterRepository.saveCharacter(target)
                                noticeText = "'${target.name}' 캐릭터를 저장했어요."
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("캐릭터 저장", color = NamiColors.Ink) }
                    TextButton(
                        onClick = {
                            menuChar = null
                            loadTargetChar = target
                            showSavedCharsDialog = true
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("불러오기 (${savedChars.size}명)", color = NamiColors.Ink) }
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

    // ---- Saved Characters List Dialog ----
    if (showSavedCharsDialog) {
        AlertDialog(
            onDismissRequest = {
                showSavedCharsDialog = false
                loadTargetChar = null
            },
            containerColor = NamiColors.Card,
            title = { Text("저장된 캐릭터 보기") },
            text = {
                if (savedChars.isEmpty()) {
                    Text(
                        text = "저장된 캐릭터가 아직 없어요.\n캐릭터 옆 ⋮ 메뉴에서 [캐릭터 저장]을 눌러 보관해 보세요.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NamiColors.Sub,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        savedChars.forEach { saved ->
                            val shape = RoundedCornerShape(10.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .background(NamiColors.SurfaceMuted)
                                    .border(1.dp, NamiColors.Line, shape)
                                    .clickable {
                                        showSavedCharsDialog = false
                                        loadChoiceSaved = saved
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${saved.name} (${saved.gender.label})",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = NamiColors.Ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "블록 ${saved.blocks.size}개",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = NamiColors.Sub,
                                    )
                                }
                                IconButton(
                                    onClick = { scope.launch { savedCharacterRepository.deleteSaved(saved.id) } },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "저장 삭제", tint = NamiColors.Danger, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSavedCharsDialog = false
                        loadTargetChar = null
                    },
                ) { Text("닫기", color = NamiColors.Sub) }
            },
        )
    }

    // ---- Load Choice Dialog: 캐릭터 추가 vs 덮어쓰기 ----
    loadChoiceSaved?.let { saved ->
        val overwriteTarget = loadTargetChar ?: selectedChar
        AlertDialog(
            onDismissRequest = {
                loadChoiceSaved = null
                loadTargetChar = null
            },
            containerColor = NamiColors.Card,
            title = { Text("'${saved.name}' 불러오기") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "어떻게 불러올까요?",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NamiColors.Ink,
                    )
                    OutlinedButton(
                        onClick = {
                            loadChoiceSaved = null
                            loadTargetChar = null
                            scope.launch {
                                repository.addCharacterFromSaved(characterId, saved)
                                noticeText = "'${saved.name}' 캐릭터를 추가했어요."
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("캐릭터 추가 (기존 캐릭터들 뒤에 추가)", color = NamiColors.Ink)
                    }
                    if (overwriteTarget != null) {
                        OutlinedButton(
                            onClick = {
                                val targetId = overwriteTarget.id
                                val targetName = overwriteTarget.name
                                loadChoiceSaved = null
                                loadTargetChar = null
                                scope.launch {
                                    repository.overwriteCharacterFromSaved(characterId, targetId, saved)
                                    noticeText = "'$targetName' 태그를 덮어썼어요."
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("덮어쓰기 ('${overwriteTarget.name}' 기존 태그 무시하고 덮어쓰기)", color = NamiColors.Danger)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        loadChoiceSaved = null
                        loadTargetChar = null
                    },
                ) { Text("취소", color = NamiColors.Sub) }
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
}

@Composable
private fun imageFieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedContainerColor = NamiColors.Card,
    focusedContainerColor = NamiColors.Card,
    unfocusedBorderColor = NamiColors.Line,
    focusedBorderColor = NamiColors.Ink,
)
