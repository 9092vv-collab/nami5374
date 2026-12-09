package space.sgu.next.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import space.sgu.next.core.media.ThumbnailCache
import space.sgu.next.core.platform.PlatformBridge
import space.sgu.next.data.character.CardCodec
import space.sgu.next.data.character.CardFields
import space.sgu.next.data.character.CharacterRepository
import space.sgu.next.ui.components.EmptyPlaceholder
import space.sgu.next.ui.components.GroupedCardRow
import space.sgu.next.ui.components.LocalThumbnail
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.components.SectionHeader
import space.sgu.next.ui.settings.CardPanel
import space.sgu.next.ui.settings.NamiSwitch
import space.sgu.next.ui.theme.NamiColors

private sealed interface EditorSubScreen {
    data class TextField(
        val title: String,
        val hint: String,
        val initial: String,
        val monospace: Boolean = false,
        val onCommit: (JsonObject, String) -> JsonObject,
    ) : EditorSubScreen

    data class LoreEntry(val index: Int) : EditorSubScreen
    data class RegexEntry(val index: Int) : EditorSubScreen
    data object Trigger : EditorSubScreen
    data object Bias : EditorSubScreen
    data object Onboarding : EditorSubScreen
}

private enum class EditorTab(val label: String) {
    Image("이미지"),
    Workshop("작업실"),
    Character("캐릭터"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharacterEditorScreen(
    characterId: String,
    repository: CharacterRepository,
    imageGenRepository: space.sgu.next.data.image.ImageGenRepository,
    imageTemplateRepository: space.sgu.next.data.image.ImageTemplateRepository,
    savedImageCharacterRepository: space.sgu.next.data.image.SavedImageCharacterRepository,
    artStyleRepository: space.sgu.next.data.style.ArtStyleRepository,
    workshopRepository: space.sgu.next.data.workshop.WorkshopRepository,
    apiRepository: space.sgu.next.data.api.ApiRepository,
    promptPresetRepository: space.sgu.next.data.preset.PromptPresetRepository,
    referenceRepository: space.sgu.next.data.reference.ReferenceRepository,
    thumbnailCache: ThumbnailCache,
    onOpenCharacter: (String) -> Unit,
    onBack: () -> Unit,
) {
    val libState by repository.state.collectAsState()
    val revisions by repository.revisions.collectAsState()
    val rev = revisions[characterId] ?: 0
    val summary = libState.items.firstOrNull { it.id == characterId }

    var card by remember(characterId) { mutableStateOf<JsonObject?>(null) }
    LaunchedEffect(characterId, rev) {
        card = repository.readCard(characterId)
    }
    LaunchedEffect(characterId) {
        imageGenRepository.load(characterId)
    }

    val scope = rememberCoroutineScope()
    var selectedTabIndex by rememberSaveable(characterId) { mutableIntStateOf(EditorTab.Workshop.ordinal) }
    var showScriptEtc by rememberSaveable(characterId) { mutableStateOf(false) }
    var subScreen by remember { mutableStateOf<EditorSubScreen?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }
    val currentStyle by artStyleRepository.currentStyle.collectAsState()
    var showMoveFolder by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showIconPicker by remember { mutableStateOf(false) }
    var showZoomIcon by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }

    fun mutate(transform: (JsonObject) -> JsonObject) {
        scope.launch {
            repository.updateCardData(characterId, transform)
        }
    }

    val cardData: JsonObject = (card?.get("data") as? JsonObject) ?: JsonObject(emptyMap())

    // Active full-screen sub-editor
    when (val sub = subScreen) {
        is EditorSubScreen.TextField -> {
            TextFieldEditorScreen(
                title = sub.title,
                hint = sub.hint,
                initialValue = sub.initial,
                monospace = sub.monospace,
                onSave = { value -> mutate { d -> sub.onCommit(d, value) } },
                onBack = { subScreen = null },
            )
            return
        }

        is EditorSubScreen.LoreEntry -> {
            val entries = CardFields.loreEntries(cardData)
            val entry = entries.getOrNull(sub.index)
            if (entry != null) {
                LoreEditorScreen(
                    entry = entry,
                    folders = entries.filter(CardFields::isLoreFolder),
                    onSave = { updated -> mutate { d -> CardFields.saveLore(d, sub.index, updated) } },
                    onDelete = { mutate { d -> CardFields.removeLore(d, sub.index) } },
                    onBack = { subScreen = null },
                )
                return
            } else {
                subScreen = null
            }
        }

        is EditorSubScreen.RegexEntry -> {
            val list = CardFields.regexList(cardData)
            val item = list.getOrNull(sub.index)
            if (item != null) {
                RegexEditorScreen(
                    regex = item,
                    onSave = { updated -> mutate { d -> CardFields.setListAt(d, CardFields.REGEX_SCRIPTS, sub.index, updated) } },
                    onDelete = { mutate { d -> CardFields.setListAt(d, CardFields.REGEX_SCRIPTS, sub.index, null) } },
                    onBack = { subScreen = null },
                )
                return
            } else {
                subScreen = null
            }
        }

        is EditorSubScreen.Trigger -> {
            val lowLevel = CardCodec.getBool(cardData, CardFields.LOW_LEVEL_ACCESS)
            TriggerEditorScreen(
                initial = CardFields.readTrigger(cardData),
                onSave = { trigger ->
                    mutate { d -> CardCodec.setAt(d, CardFields.TRIGGER_SCRIPT, CardFields.buildTriggerJson(trigger, lowLevel)) }
                },
                onBack = { subScreen = null },
            )
            return
        }

        is EditorSubScreen.Bias -> {
            BiasEditorScreen(
                initialRows = CardFields.readBias(cardData),
                onSave = { rows -> mutate { d -> CardFields.setBias(d, rows) } },
                onBack = { subScreen = null },
            )
            return
        }

        is EditorSubScreen.Onboarding -> {
            OnboardingEditorScreen(
                initial = CardFields.readOnboarding(cardData),
                onSave = { updated -> mutate { d -> CardCodec.setAt(d, CardFields.ONBOARDING, updated) } },
                onBack = { subScreen = null },
            )
            return
        }

        null -> Unit
    }

    fun handleBack() {
        when {
            showExportDialog -> showExportDialog = false
            showZoomIcon -> showZoomIcon = false
            showIconPicker -> showIconPicker = false
            showMoveFolder -> showMoveFolder = false
            showDeleteConfirm -> showDeleteConfirm = false
            showScriptEtc -> showScriptEtc = false
            selectedTabIndex != EditorTab.Workshop.ordinal -> selectedTabIndex = EditorTab.Workshop.ordinal
            else -> onBack()
        }
    }

    BackHandler { handleBack() }

    val charName = CardCodec.getString(cardData, CardFields.NAME).ifBlank { summary?.name ?: "이름 없는 캐릭터" }

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            Column {
                NamiTopBar(
                    title = if (showScriptEtc) "스크립트 · 기타" else charName,
                    subtitle = if (showScriptEtc) charName else summary?.folder?.let { "폴더: $it" } ?: "캐릭터 편집",
                    onBack = ::handleBack,
                    actions = {
                        IconButton(onClick = { showScriptEtc = !showScriptEtc }) {
                            Icon(
                                imageVector = Icons.Outlined.Tune,
                                contentDescription = "스크립트 · 기타",
                                tint = if (showScriptEtc) NamiColors.Accent else NamiColors.Ink,
                            )
                        }
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = "더보기", tint = NamiColors.Ink)
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                                containerColor = NamiColors.Card,
                            ) {
                                DropdownMenuItem(
                                    text = { Text("내보내기 (RisuAI)") },
                                    onClick = { menuExpanded = false; showExportDialog = true },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (showScriptEtc) "스크립트 · 기타 닫기" else "스크립트 · 기타 열기") },
                                    onClick = { menuExpanded = false; showScriptEtc = !showScriptEtc },
                                )
                                DropdownMenuItem(
                                    text = { Text("폴더 이동") },
                                    onClick = { menuExpanded = false; showMoveFolder = true },
                                )
                                DropdownMenuItem(
                                    text = { Text("복제") },
                                    onClick = {
                                        menuExpanded = false
                                        scope.launch {
                                            val newId = repository.duplicateCharacter(characterId)
                                            onOpenCharacter(newId)
                                        }
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("삭제", color = NamiColors.Danger) },
                                    onClick = { menuExpanded = false; showDeleteConfirm = true },
                                )
                            }
                        }
                    },
                )
                if (!showScriptEtc) {
                    EditorPillTabs(
                        tabs = EditorTab.entries.map { it.label },
                        selectedIndex = selectedTabIndex,
                        onSelect = { selectedTabIndex = it },
                    )
                }
            }
        },
    ) { pad ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = pad.calculateTopPadding()),
        ) {
            if (showScriptEtc) {
                ScriptAndEtcContent(
                    data = cardData,
                    onMutate = ::mutate,
                    onOpenSub = { subScreen = it },
                )
            } else {
                when (EditorTab.entries[selectedTabIndex.coerceIn(0, EditorTab.entries.lastIndex)]) {
                    EditorTab.Image -> space.sgu.next.ui.image.CharacterImageTab(
                        characterId = characterId,
                        repository = imageGenRepository,
                        templateRepository = imageTemplateRepository,
                        savedCharacterRepository = savedImageCharacterRepository,
                        artStyleRepository = artStyleRepository,
                    )

                    EditorTab.Workshop -> space.sgu.next.ui.workshop.WorkshopTab(
                        characterId = characterId,
                        workshopRepository = workshopRepository,
                        apiRepository = apiRepository,
                        promptPresetRepository = promptPresetRepository,
                        referenceRepository = referenceRepository,
                    )

                    EditorTab.Character -> CharacterBasicContent(
                        characterId = characterId,
                        iconFile = summary?.iconFile,
                        iconStamp = (summary?.iconStamp ?: 0L) + rev.toLong(),
                        thumbnailCache = thumbnailCache,
                        data = cardData,
                        onPickIcon = { showIconPicker = true },
                        onZoomIcon = { showZoomIcon = true },
                        onMutate = ::mutate,
                        onOpenSub = { subScreen = it },
                    )
                }
            }
        }
    }

    if (showMoveFolder) {
        val currentFolder = summary?.folder
        val options: List<Pair<String?, String>> =
            listOf(null to "폴더 없음") + libState.folders.map { it to it }
        AlertDialog(
            onDismissRequest = { showMoveFolder = false },
            containerColor = NamiColors.Card,
            title = { Text("폴더 이동") },
            text = {
                Column {
                    options.forEach { (folderValue, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showMoveFolder = false
                                    scope.launch { repository.moveToFolder(characterId, folderValue) }
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = currentFolder == folderValue, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(label, style = MaterialTheme.typography.bodyMedium, color = NamiColors.Ink)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMoveFolder = false }) { Text("닫기", color = NamiColors.Sub) }
            },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = NamiColors.Card,
            title = { Text("캐릭터 삭제") },
            text = { Text("'$charName' 캐릭터와 저장된 카드 데이터를 삭제할까요? 이 작업은 되돌릴 수 없습니다.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        scope.launch {
                            repository.deleteCharacter(characterId)
                            onBack()
                        }
                    },
                ) { Text("삭제", color = NamiColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }

    if (showIconPicker) {
        val imgDoc by imageGenRepository.stateFor(characterId).collectAsState()
        val galleryFiles = remember(imgDoc.iconGallery) {
            imgDoc.iconGallery.map { it to imageGenRepository.imageFile(characterId, it) }
                .filter { it.second.exists() }
        }
        AlertDialog(
            onDismissRequest = { showIconPicker = false },
            containerColor = NamiColors.Card,
            title = { Text("등록된 아이콘 이미지 선택") },
            text = {
                if (galleryFiles.isEmpty()) {
                    Text(
                        text = "등록된 아이콘 이미지가 없어요.\n[이미지] 탭에서 이미지를 생성한 뒤 [등록] 버튼을 눌러 추가해 주세요.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NamiColors.Sub,
                    )
                } else {
                    val rows = remember(galleryFiles) { galleryFiles.chunked(2) }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 460.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        rows.forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                row.forEach { (fileName, file) ->
                                    val bmp = space.sgu.next.ui.image.rememberDiskImageBitmap(file)
                                    val shape = RoundedCornerShape(12.dp)
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(832f / 1216f)
                                            .clip(shape)
                                            .background(NamiColors.SurfaceMuted)
                                            .border(1.dp, NamiColors.Line, shape)
                                            .clickable {
                                                showIconPicker = false
                                                scope.launch { repository.setIcon(characterId, file) }
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (bmp != null) {
                                            androidx.compose.foundation.Image(
                                                bitmap = bmp,
                                                contentDescription = fileName,
                                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                                alignment = Alignment.TopCenter,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                scope.launch { imageGenRepository.removeIconFromGallery(characterId, fileName) }
                                            },
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(6.dp)
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.45f)),
                                        ) {
                                            Icon(
                                                Icons.Outlined.Delete,
                                                contentDescription = "목록에서 제거",
                                                tint = Color.White,
                                                modifier = Modifier.size(15.dp),
                                            )
                                        }
                                    }
                                }
                                repeat(2 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showIconPicker = false }) { Text("닫기", color = NamiColors.Sub) }
            },
        )
    }

    if (showZoomIcon) {
        val icon = summary?.iconFile
        if (icon != null && icon.exists()) {
            space.sgu.next.ui.image.FullscreenImageDialog(
                file = icon,
                caption = summary.name,
                artStyle = currentStyle,
                onDismiss = { showZoomIcon = false },
            )
        } else {
            showZoomIcon = false
        }
    }

    if (showExportDialog) {
        val imgDoc by imageGenRepository.stateFor(characterId).collectAsState()
        val presetImageCount = remember(imgDoc.presets) {
            imgDoc.presets.count { it.images.isNotEmpty() }
        }
        val hasIcon = summary?.iconFile?.isFile == true
        var exporting by remember { mutableStateOf(false) }
        var exportStatus by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { if (!exporting) showExportDialog = false },
            containerColor = NamiColors.Card,
            title = { Text("RisuAI로 내보내기") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = buildString {
                            append(if (hasIcon) "아이콘 포함" else "아이콘 없음")
                            append(" · 프리셋 에셋 ${presetImageCount}장")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = NamiColors.Sub,
                    )
                    space.sgu.next.data.character.RisuExportFormat.entries.forEach { fmt ->
                        val shape = RoundedCornerShape(12.dp)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .background(NamiColors.SurfaceMuted)
                                .border(1.dp, NamiColors.Line, shape)
                                .clickable(enabled = !exporting) {
                                    exporting = true
                                    exportStatus = "${fmt.label} 생성 중..."
                                    scope.launch {
                                        val result = runCatching {
                                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                val latestCard = repository.readCard(characterId)
                                                val latestImg = imageGenRepository.load(characterId)
                                                space.sgu.next.data.character.RisuCardExporter.export(
                                                    characterId = characterId,
                                                    card = latestCard,
                                                    characterDir = repository.characterDir(characterId),
                                                    imageDoc = latestImg,
                                                    imageGenRepository = imageGenRepository,
                                                    format = fmt,
                                                )
                                            }
                                        }
                                        result.onSuccess { exported ->
                                            val picker = PlatformBridge.pickFileToSave
                                            if (picker != null) {
                                                picker("RisuAI 카드 저장 (${fmt.label})", exported.fileName) { outFile ->
                                                    if (outFile != null) {
                                                        scope.launch {
                                                            val saved = runCatching {
                                                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                                    outFile.writeBytes(exported.bytes)
                                                                }
                                                            }
                                                            exporting = false
                                                            if (saved.isSuccess) {
                                                                exportStatus = "저장 완료: ${outFile.name}"
                                                            } else {
                                                                exportStatus = "저장 실패: ${saved.exceptionOrNull()?.message ?: "알 수 없는 오류"}"
                                                            }
                                                        }
                                                    } else {
                                                        exporting = false
                                                        exportStatus = null
                                                    }
                                                }
                                            } else {
                                                val fallbackDir = java.io.File(repository.characterDir(characterId).parentFile?.parentFile ?: repository.characterDir(characterId), "exports")
                                                val saved = runCatching {
                                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                        fallbackDir.mkdirs()
                                                        java.io.File(fallbackDir, exported.fileName).writeBytes(exported.bytes)
                                                    }
                                                }
                                                exporting = false
                                                exportStatus = if (saved.isSuccess) {
                                                    "저장 완료: exports/${exported.fileName}"
                                                } else {
                                                    "저장 실패: ${saved.exceptionOrNull()?.message ?: "알 수 없는 오류"}"
                                                }
                                            }
                                        }.onFailure { err ->
                                            exporting = false
                                            exportStatus = "내보내기 실패: ${err.message ?: "알 수 없는 오류"}"
                                        }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = fmt.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = NamiColors.Ink,
                            )
                            Text(
                                text = fmt.hint,
                                style = MaterialTheme.typography.bodySmall,
                                color = NamiColors.Sub,
                            )
                        }
                    }
                    exportStatus?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (msg.startsWith("저장 완료")) NamiColors.Accent else NamiColors.Sub,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !exporting, onClick = { showExportDialog = false }) {
                    Text("닫기", color = NamiColors.Sub)
                }
            },
        )
    }
}

@Composable
private fun EditorPillTabs(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(50))
            .background(NamiColors.Pill)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tabs.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(if (selected) NamiColors.Card else Color.Transparent)
                    .clickable { onSelect(idx) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) NamiColors.Ink else NamiColors.Sub,
                )
            }
        }
    }
}

// ---------- 캐릭터 기본 탭 (프로필 · 본문 · 추가 첫 메시지 · 로어북) ----------

@Composable
private fun CharacterBasicContent(
    characterId: String,
    iconFile: java.io.File?,
    iconStamp: Long,
    thumbnailCache: ThumbnailCache,
    data: JsonObject,
    onPickIcon: () -> Unit,
    onZoomIcon: () -> Unit,
    onMutate: ((JsonObject) -> JsonObject) -> Unit,
    onOpenSub: (EditorSubScreen) -> Unit,
) {
    var name by remember(characterId, data) { mutableStateOf(CardCodec.getString(data, CardFields.NAME)) }

    var showLoreSettings by remember { mutableStateOf(false) }
    var newLoreFolderDialog by remember { mutableStateOf(false) }
    var newLoreFolderName by remember { mutableStateOf("") }
    val expandedFolders = remember { mutableStateMapOf<String, Boolean>() }

    val description = CardCodec.getString(data, CardFields.DESCRIPTION)
    val firstMes = CardCodec.getString(data, CardFields.FIRST_MESSAGE)
    val creatorNotes = CardCodec.getString(data, CardFields.CREATOR_NOTES)
    val alts = CardFields.alternateGreetings(data)
    val loreAll = CardFields.loreEntries(data)
    val loreFolders = loreAll.mapIndexedNotNull { idx, e -> if (CardFields.isLoreFolder(e)) idx to e else null }
    val loreFolderKeys = loreFolders.map { CardFields.loreFolderKey(it.second) }.toSet()
    val looseLore = loreAll.mapIndexedNotNull { idx, e ->
        if (!CardFields.isLoreFolder(e) && CardFields.str(e, "folder") !in loreFolderKeys) idx to e else null
    }

    val loreBook = CardCodec.getAt(data, CardFields.LORE_BOOK) as? JsonObject
    var tokenBudget by remember(loreBook) { mutableStateOf(CardFields.num(loreBook, "token_budget")?.toInt()?.toString().orEmpty()) }
    var scanDepth by remember(loreBook) { mutableStateOf(CardFields.num(loreBook, "scan_depth")?.toInt()?.toString().orEmpty()) }
    val recursiveScan = CardFields.bool(loreBook, "recursive_scanning")
    val fullWordMatch = CardFields.bool(loreBook, "full_word_matching")

    val nameDirty = name != CardCodec.getString(data, CardFields.NAME)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 48.dp),
    ) {
        item(key = "sec_profile") { SectionHeader("기본 정보") }
        item(key = "profile_card") {
            CardPanel {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    LocalThumbnail(
                        file = iconFile,
                        cache = thumbnailCache,
                        stamp = iconStamp,
                        alignment = Alignment.TopCenter,
                        modifier = Modifier
                            .size(width = 96.dp, height = 140.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, NamiColors.Line, RoundedCornerShape(14.dp))
                            .clickable(enabled = iconFile != null, onClick = onZoomIcon),
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = name.ifBlank { "이름 없는 캐릭터" },
                            style = MaterialTheme.typography.titleMedium,
                            color = NamiColors.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        OutlinedButton(onClick = onPickIcon) {
                            Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("아이콘 선택", color = NamiColors.Ink)
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("캐릭터 이름 ({{char}})") },
                        singleLine = true,
                        colors = editorFieldColors(),
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        enabled = nameDirty,
                        onClick = {
                            onMutate { d -> CardCodec.setAt(d, CardFields.NAME, JsonPrimitive(name.trim())) }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                    ) {
                        Text(if (nameDirty) "저장" else "저장됨")
                    }
                }
            }
        }

        item(key = "sec_core") { SectionHeader("핵심 텍스트") }
        item(key = "row_desc") {
            GroupedCardRow(
                index = 0,
                total = 3,
                title = "캐릭터 디스크립션",
                subtitle = previewText(description, "성격, 외모, 배경, 말투, 세계관과 규칙"),
                icon = Icons.Outlined.Description,
                onClick = {
                    onOpenSub(
                        EditorSubScreen.TextField(
                            title = "캐릭터 디스크립션",
                            hint = "성격, 외모, 배경, 말투, 세계관과 규칙 등 카드의 핵심 정의입니다.",
                            initial = description,
                            onCommit = { d, v -> CardCodec.setAt(d, CardFields.DESCRIPTION, JsonPrimitive(v)) },
                        ),
                    )
                },
            )
        }
        item(key = "row_first_mes") {
            GroupedCardRow(
                index = 1,
                total = 3,
                title = "첫 메세지",
                subtitle = previewText(firstMes, "채팅을 시작할 때 캐릭터가 보내는 첫 메시지"),
                icon = Icons.Outlined.Description,
                onClick = {
                    onOpenSub(
                        EditorSubScreen.TextField(
                            title = "첫 메세지",
                            hint = "채팅을 시작할 때 캐릭터가 보내는 첫 메시지입니다.",
                            initial = firstMes,
                            onCommit = { d, v -> CardCodec.setAt(d, CardFields.FIRST_MESSAGE, JsonPrimitive(v)) },
                        ),
                    )
                },
            )
        }
        item(key = "row_creator_notes") {
            GroupedCardRow(
                index = 2,
                total = 3,
                title = "제작자 코멘트",
                subtitle = previewText(creatorNotes, "채팅 전 유저에게 보여주는 제작자 안내"),
                icon = Icons.Outlined.Description,
                onClick = {
                    onOpenSub(
                        EditorSubScreen.TextField(
                            title = "제작자 코멘트",
                            hint = "채팅 전 유저에게 보여주는 안내 문구입니다 (모델에는 전송되지 않음).",
                            initial = creatorNotes,
                            onCommit = { d, v -> CardCodec.setAt(d, CardFields.CREATOR_NOTES, JsonPrimitive(v)) },
                        ),
                    )
                },
            )
        }

        item(key = "sec_alts") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionHeader("추가 첫 메세지 (${alts.size}개)", modifier = Modifier.weight(1f))
                OutlinedButton(
                    onClick = {
                        val nextIdx = alts.size
                        onMutate { d -> CardFields.setAlternateGreetings(d, CardFields.alternateGreetings(d) + "") }
                        onOpenSub(
                            EditorSubScreen.TextField(
                                title = "추가 첫 메세지 ${nextIdx + 1}",
                                hint = "첫 메세지 대신 고를 수 있는 대체 오프닝입니다.",
                                initial = "",
                                onCommit = { d, v ->
                                    val list = CardFields.alternateGreetings(d).toMutableList()
                                    if (nextIdx in list.indices) list[nextIdx] = v else list.add(v)
                                    CardFields.setAlternateGreetings(d, list)
                                },
                            ),
                        )
                    },
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("추가", color = NamiColors.Ink)
                }
            }
        }
        alts.forEachIndexed { idx, greeting ->
            item(key = "alt_$idx") {
                GroupedCardRow(
                    index = idx,
                    total = alts.size,
                    title = "추가 첫 메세지 ${idx + 1}",
                    subtitle = previewText(greeting, "(비어 있음)"),
                    trailing = {
                        IconButton(
                            onClick = {
                                onMutate { d ->
                                    val list = CardFields.alternateGreetings(d).toMutableList()
                                    if (idx in list.indices) list.removeAt(idx)
                                    CardFields.setAlternateGreetings(d, list)
                                }
                            },
                        ) {
                            Icon(Icons.Outlined.Delete, contentDescription = "삭제", tint = NamiColors.Sub)
                        }
                    },
                    onClick = {
                        onOpenSub(
                            EditorSubScreen.TextField(
                                title = "추가 첫 메세지 ${idx + 1}",
                                hint = "첫 메세지 대신 고를 수 있는 대체 오프닝입니다.",
                                initial = greeting,
                                onCommit = { d, v ->
                                    val list = CardFields.alternateGreetings(d).toMutableList()
                                    if (idx in list.indices) list[idx] = v
                                    CardFields.setAlternateGreetings(d, list)
                                },
                            ),
                        )
                    },
                )
            }
        }

        // ---------- 로어북 ----------
        item(key = "sec_lore") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SectionHeader(
                    "로어북 (${loreAll.count { !CardFields.isLoreFolder(it) }}개)",
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { showLoreSettings = !showLoreSettings }) {
                    Icon(
                        Icons.Outlined.Tune,
                        contentDescription = "로어북 설정",
                        tint = if (showLoreSettings) NamiColors.Accent else NamiColors.Sub,
                    )
                }
                IconButton(onClick = { newLoreFolderName = ""; newLoreFolderDialog = true }) {
                    Icon(Icons.Outlined.CreateNewFolder, contentDescription = "로어북 폴더 추가", tint = NamiColors.Ink)
                }
                OutlinedButton(
                    onClick = {
                        val nextIndex = loreAll.size
                        onMutate { d -> CardFields.addLore(d, CardFields.newLoreEntry()).first }
                        onOpenSub(EditorSubScreen.LoreEntry(nextIndex))
                    },
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("항목", color = NamiColors.Ink)
                }
            }
        }

        item(key = "lore_settings_panel") {
            AnimatedVisibility(visible = showLoreSettings) {
                Column(Modifier.padding(bottom = 10.dp)) {
                    CardPanel {
                        Text("로어북 스캔 설정", style = MaterialTheme.typography.titleSmall, color = NamiColors.Ink)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = tokenBudget,
                                onValueChange = { tokenBudget = it },
                                label = { Text("토큰 예산 (비움=전역)") },
                                singleLine = true,
                                colors = editorFieldColors(),
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = scanDepth,
                                onValueChange = { scanDepth = it },
                                label = { Text("스캔 깊이 (비움=전역)") },
                                singleLine = true,
                                colors = editorFieldColors(),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("재귀 스캔 (Recursive)", style = MaterialTheme.typography.bodyMedium, color = NamiColors.Ink)
                            NamiSwitch(checked = recursiveScan) { on ->
                                onMutate { d -> CardCodec.setAt(d, CardFields.LORE_BOOK + "recursive_scanning", JsonPrimitive(on)) }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("전체 단어 일치 (Full Word)", style = MaterialTheme.typography.bodyMedium, color = NamiColors.Ink)
                            NamiSwitch(checked = fullWordMatch) { on ->
                                onMutate { d -> CardCodec.setAt(d, CardFields.LORE_BOOK + "full_word_matching", JsonPrimitive(on)) }
                            }
                        }
                        Button(
                            onClick = {
                                onMutate { d ->
                                    var next = d
                                    val tb = tokenBudget.trim().toIntOrNull()
                                    val sd = scanDepth.trim().toIntOrNull()
                                    next = CardCodec.setAt(next, CardFields.LORE_BOOK + "token_budget", tb?.let(::JsonPrimitive) ?: JsonNull)
                                    next = CardCodec.setAt(next, CardFields.LORE_BOOK + "scan_depth", sd?.let(::JsonPrimitive) ?: JsonNull)
                                    next
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("로어북 설정 저장") }
                    }
                }
            }
        }

        loreFolders.forEach { (folderIdx, folderObj) ->
            val fKey = CardFields.loreFolderKey(folderObj)
            val kids = loreAll.mapIndexedNotNull { idx, e ->
                if (!CardFields.isLoreFolder(e) && CardFields.str(e, "folder") == fKey) idx to e else null
            }
            val expanded = expandedFolders[fKey] ?: false
            val folderAlways = CardFields.bool(folderObj, "constant")

            item(key = "lf_$fKey") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(NamiColors.SurfaceMuted)
                        .border(1.dp, NamiColors.Line, RoundedCornerShape(14.dp))
                        .clickable { expandedFolders[fKey] = !expanded }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Outlined.KeyboardArrowDown else Icons.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        tint = NamiColors.Sub,
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Outlined.Folder, contentDescription = null, tint = NamiColors.Ink, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${CardFields.loreName(folderObj).ifBlank { "폴더" }} (${kids.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = NamiColors.Ink,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    NamiSwitch(checked = folderAlways) { on ->
                        onMutate { d -> CardFields.setLoreFolderAlways(d, folderIdx, on) }
                    }
                    IconButton(onClick = { onOpenSub(EditorSubScreen.LoreEntry(folderIdx)) }) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "폴더 편집", tint = NamiColors.Sub)
                    }
                }
            }

            if (expanded) {
                kids.forEachIndexed { kIdx, (entryIdx, entryObj) ->
                    item(key = "le_$entryIdx") {
                        LoreRowItem(
                            index = kIdx,
                            total = kids.size,
                            entry = entryObj,
                            onClick = { onOpenSub(EditorSubScreen.LoreEntry(entryIdx)) },
                        )
                    }
                }
                item(key = "lf_add_$fKey") {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        TextButton(
                            onClick = {
                                val nextIndex = loreAll.size
                                onMutate { d -> CardFields.addLore(d, CardFields.newLoreEntry(fKey)).first }
                                onOpenSub(EditorSubScreen.LoreEntry(nextIndex))
                            },
                        ) {
                            Text("+ 이 폴더에 로어북 항목 추가", color = NamiColors.Sub)
                        }
                    }
                }
            }
        }

        if (looseLore.isNotEmpty()) {
            if (loreFolders.isNotEmpty()) {
                item(key = "lore_loose_header") {
                    Text(
                        text = "폴더 없음",
                        style = MaterialTheme.typography.labelLarge,
                        color = NamiColors.Sub,
                        modifier = Modifier.padding(start = 20.dp, top = 10.dp, bottom = 6.dp),
                    )
                }
            }
            looseLore.forEachIndexed { idx, (entryIdx, entryObj) ->
                item(key = "le_loose_$entryIdx") {
                    LoreRowItem(
                        index = idx,
                        total = looseLore.size,
                        entry = entryObj,
                        onClick = { onOpenSub(EditorSubScreen.LoreEntry(entryIdx)) },
                    )
                }
            }
        }
    }

    if (newLoreFolderDialog) {
        AlertDialog(
            onDismissRequest = { newLoreFolderDialog = false },
            containerColor = NamiColors.Card,
            title = { Text("로어북 폴더 추가") },
            text = {
                OutlinedTextField(
                    value = newLoreFolderName,
                    onValueChange = { newLoreFolderName = it },
                    placeholder = { Text("폴더 이름", color = NamiColors.Sub) },
                    singleLine = true,
                    colors = editorFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newLoreFolderName.isNotBlank(),
                    onClick = {
                        val folderName = newLoreFolderName.trim()
                        newLoreFolderDialog = false
                        onMutate { d -> CardFields.addLore(d, CardFields.newLoreFolder(folderName)).first }
                    },
                ) { Text("추가", color = NamiColors.Ink) }
            },
            dismissButton = {
                TextButton(onClick = { newLoreFolderDialog = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }
}

@Composable
private fun LoreRowItem(
    index: Int,
    total: Int,
    entry: JsonObject,
    onClick: () -> Unit,
) {
    val name = CardFields.loreName(entry).ifBlank { "(이름 없는 항목)" }
    val keys = CardFields.loreKeysText(entry)
    val constant = CardFields.bool(entry, "constant")
    val order = CardFields.loreInsertOrder(entry)
    val subtitle = buildString {
        if (constant) append("상시") else append(keys.ifBlank { "키 없음" })
        append(" · 순서 $order · ${CardFields.str(entry, "content").length}자")
    }
    GroupedCardRow(
        index = index,
        total = total,
        title = name,
        subtitle = subtitle,
        onClick = onClick,
    )
}

// ---------- 스크립트 · 기타 화면 ----------

@Composable
private fun ScriptAndEtcContent(
    data: JsonObject,
    onMutate: ((JsonObject) -> JsonObject) -> Unit,
    onOpenSub: (EditorSubScreen) -> Unit,
) {
    val bgHtml = CardCodec.getString(data, CardFields.BACKGROUND_HTML)
    val regexes = CardFields.regexList(data)
    val trigger = CardFields.readTrigger(data)
    val defaultVars = CardCodec.getString(data, CardFields.DEFAULT_VARIABLES)
    val customToggles = CardCodec.getString(data, CardFields.CUSTOM_TOGGLES)
    val onboarding = CardFields.readOnboarding(data)
    val lowLevel = CardCodec.getBool(data, CardFields.LOW_LEVEL_ACCESS)

    val biasRows = CardFields.readBias(data)
    val exampleMsg = CardCodec.getString(data, CardFields.EXAMPLE_MESSAGE)
    val systemPrompt = CardCodec.getString(data, CardFields.SYSTEM_PROMPT)
    val globalNote = CardCodec.getString(data, CardFields.REPLACE_GLOBAL_NOTE)
    val additionalText = CardCodec.getString(data, CardFields.ADDITIONAL_TEXT)
    val translatorNote = CardCodec.getString(data, CardFields.TRANSLATOR_NOTE)
    val hideChatIcon = CardCodec.getBool(data, CardFields.HIDE_CHAT_ICON)
    val utilityBot = CardCodec.getBool(data, CardFields.UTILITY_BOT)
    val escapeOutput = CardCodec.getBool(data, CardFields.ESCAPE_OUTPUT)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 48.dp),
    ) {
        item(key = "sec_script") { SectionHeader("스크립트") }
        item(key = "s_bg") {
            GroupedCardRow(
                index = 0,
                total = 6,
                title = "백그라운드 임베딩",
                subtitle = previewText(bgHtml, "채팅 배경 HTML/CSS ({{bg::...}}, {{audio::...}})"),
                icon = Icons.Outlined.Code,
                onClick = {
                    onOpenSub(
                        EditorSubScreen.TextField(
                            title = "백그라운드 임베딩",
                            hint = "채팅 배경에 삽입되는 마크다운/HTML입니다.",
                            initial = bgHtml,
                            monospace = true,
                            onCommit = { d, v -> CardCodec.setAt(d, CardFields.BACKGROUND_HTML, JsonPrimitive(v)) },
                        ),
                    )
                },
            )
        }
        item(key = "s_trigger") {
            GroupedCardRow(
                index = 1,
                total = 6,
                title = "트리거 스크립트 (Lua / V2)",
                subtitle = "${if (trigger.mode == CardFields.TriggerMode.Lua) "Lua" else "V2 JSON"} · ${trigger.code.length}자",
                icon = Icons.Outlined.Code,
                onClick = { onOpenSub(EditorSubScreen.Trigger) },
            )
        }
        item(key = "s_vars") {
            GroupedCardRow(
                index = 2,
                total = 6,
                title = "기본 변수",
                subtitle = previewText(defaultVars, "한 줄에 하나씩 이름=값 (예: hp=100)"),
                onClick = {
                    onOpenSub(
                        EditorSubScreen.TextField(
                            title = "기본 변수",
                            hint = "채팅 시작 시 설정되는 초기 변수입니다 (한 줄에 하나씩 이름=값).",
                            initial = defaultVars,
                            monospace = true,
                            onCommit = { d, v -> CardCodec.setAt(d, CardFields.DEFAULT_VARIABLES, JsonPrimitive(v)) },
                        ),
                    )
                },
            )
        }
        item(key = "s_toggles") {
            GroupedCardRow(
                index = 3,
                total = 6,
                title = "커스텀 토글",
                subtitle = previewText(customToggles, "RisuAI 유저용 프롬프트 토글 정의"),
                onClick = {
                    onOpenSub(
                        EditorSubScreen.TextField(
                            title = "커스텀 토글",
                            hint = "RisuAI에서 유저에게 보이는 프롬프트 토글 정의입니다.",
                            initial = customToggles,
                            monospace = true,
                            onCommit = { d, v -> CardCodec.setAt(d, CardFields.CUSTOM_TOGGLES, JsonPrimitive(v)) },
                        ),
                    )
                },
            )
        }
        item(key = "s_onb") {
            val onbEnabled = CardFields.bool(onboarding, "enabled")
            val onbMode = CardFields.str(onboarding, "mode").ifBlank { "form" }
            GroupedCardRow(
                index = 4,
                total = 6,
                title = "온보딩",
                subtitle = if (onbEnabled) "켜짐 · ${if (onbMode == "html") "HTML" else "폼 질문"}" else "꺼짐",
                onClick = { onOpenSub(EditorSubScreen.Onboarding) },
            )
        }
        item(key = "s_lowlevel") {
            GroupedCardRow(
                index = 5,
                total = 6,
                title = "저수준 접근 (Low Level Access)",
                subtitle = "스크립트가 모델과 저장소에 직접 접근할 수 있도록 허용",
                trailing = {
                    NamiSwitch(checked = lowLevel) { on ->
                        onMutate { d -> CardCodec.setAt(d, CardFields.LOW_LEVEL_ACCESS, JsonPrimitive(on)) }
                    }
                },
            )
        }

        // 정규식 스크립트 리스트
        item(key = "sec_regex") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionHeader("정규식 스크립트 (${regexes.size}개)", modifier = Modifier.weight(1f))
                OutlinedButton(
                    onClick = {
                        val nextIdx = regexes.size
                        onMutate { d -> CardFields.appendList(d, CardFields.REGEX_SCRIPTS, CardFields.newRegex()).first }
                        onOpenSub(EditorSubScreen.RegexEntry(nextIdx))
                    },
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("추가", color = NamiColors.Ink)
                }
            }
        }
        regexes.forEachIndexed { idx, rx ->
            item(key = "rx_$idx") {
                val title = CardFields.str(rx, "comment").ifBlank { "(이름 없는 정규식)" }
                val typeLabel = CardFields.regexTypeLabel(CardFields.str(rx, "type"))
                val disabledTag = if (CardFields.bool(rx, "disabled")) " · 꺼짐" else ""
                GroupedCardRow(
                    index = idx,
                    total = regexes.size,
                    title = title,
                    subtitle = "$typeLabel$disabledTag · IN: ${CardFields.str(rx, "in").take(40)}",
                    onClick = { onOpenSub(EditorSubScreen.RegexEntry(idx)) },
                )
            }
        }

        // ---------- 기타 ----------
        item(key = "sec_etc") { SectionHeader("기타") }
        item(key = "etc_meta_card") {
            var nickname by remember(data) { mutableStateOf(CardCodec.getString(data, CardFields.NICKNAME)) }
            var creator by remember(data) { mutableStateOf(CardCodec.getString(data, CardFields.CREATOR)) }
            var version by remember(data) { mutableStateOf(CardCodec.getString(data, CardFields.VERSION)) }
            val metaDirty = nickname != CardCodec.getString(data, CardFields.NICKNAME) ||
                creator != CardCodec.getString(data, CardFields.CREATOR) ||
                version != CardCodec.getString(data, CardFields.VERSION)

            Column(Modifier.padding(bottom = 10.dp)) {
                CardPanel {
                    OutlinedTextField(
                        value = nickname,
                        onValueChange = { nickname = it },
                        label = { Text("닉네임 (비워 두면 캐릭터 이름 사용)") },
                        singleLine = true,
                        colors = editorFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = creator,
                            onValueChange = { creator = it },
                            label = { Text("제작자") },
                            singleLine = true,
                            colors = editorFieldColors(),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = version,
                            onValueChange = { version = it },
                            label = { Text("버전") },
                            singleLine = true,
                            colors = editorFieldColors(),
                            modifier = Modifier.weight(0.6f),
                        )
                    }
                    Button(
                        enabled = metaDirty,
                        onClick = {
                            onMutate { d ->
                                var next = CardCodec.setAt(d, CardFields.NICKNAME, JsonPrimitive(nickname.trim()))
                                next = CardCodec.setAt(next, CardFields.CREATOR, JsonPrimitive(creator.trim()))
                                next = CardCodec.setAt(next, CardFields.VERSION, JsonPrimitive(version.trim()))
                                next
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (metaDirty) "닉네임 · 제작자 · 버전 저장" else "저장됨")
                    }
                }
            }
        }
        item(key = "e_bias") {
            GroupedCardRow(
                index = 0,
                total = 9,
                title = "Bias",
                subtitle = if (biasRows.isEmpty()) "없음" else "${biasRows.size}개 항목",
                onClick = { onOpenSub(EditorSubScreen.Bias) },
            )
        }
        item(key = "e_example") {
            GroupedCardRow(
                index = 1,
                total = 9,
                title = "예시 대화",
                subtitle = previewText(exampleMsg, "<START>, {{user}}:, {{char}}: 형식"),
                onClick = {
                    onOpenSub(
                        EditorSubScreen.TextField(
                            title = "예시 대화",
                            hint = "<START>, {{user}}:, {{char}}: 형식의 예시 대화입니다.",
                            initial = exampleMsg,
                            onCommit = { d, v -> CardCodec.setAt(d, CardFields.EXAMPLE_MESSAGE, JsonPrimitive(v)) },
                        ),
                    )
                },
            )
        }
        item(key = "e_sysprompt") {
            GroupedCardRow(
                index = 2,
                total = 9,
                title = "시스템 프롬프트",
                subtitle = previewText(systemPrompt, "유저의 메인 프롬프트를 덮어씀"),
                onClick = {
                    onOpenSub(
                        EditorSubScreen.TextField(
                            title = "시스템 프롬프트",
                            hint = "설정하면 유저의 메인 프롬프트를 덮어씁니다.",
                            initial = systemPrompt,
                            onCommit = { d, v -> CardCodec.setAt(d, CardFields.SYSTEM_PROMPT, JsonPrimitive(v)) },
                        ),
                    )
                },
            )
        }
        item(key = "e_global") {
            GroupedCardRow(
                index = 3,
                total = 9,
                title = "글로벌 노트 덮어쓰기",
                subtitle = previewText(globalNote, "유저의 글로벌 노트(탈옥)를 대체"),
                onClick = {
                    onOpenSub(
                        EditorSubScreen.TextField(
                            title = "글로벌 노트 덮어쓰기",
                            hint = "설정하면 유저의 글로벌 노트(Post-History Instructions)를 대체합니다.",
                            initial = globalNote,
                            onCommit = { d, v -> CardCodec.setAt(d, CardFields.REPLACE_GLOBAL_NOTE, JsonPrimitive(v)) },
                        ),
                    )
                },
            )
        }
        item(key = "e_addtext") {
            GroupedCardRow(
                index = 4,
                total = 9,
                title = "추가 디스크립션",
                subtitle = previewText(additionalText, "디스크립션 뒤에 덧붙는 글"),
                onClick = {
                    onOpenSub(
                        EditorSubScreen.TextField(
                            title = "추가 디스크립션",
                            hint = "캐릭터 디스크립션 뒤에 덧붙는 추가 텍스트입니다.",
                            initial = additionalText,
                            onCommit = { d, v -> CardCodec.setAt(d, CardFields.ADDITIONAL_TEXT, JsonPrimitive(v)) },
                        ),
                    )
                },
            )
        }
        item(key = "e_trans") {
            GroupedCardRow(
                index = 5,
                total = 9,
                title = "번역가의 노트",
                subtitle = previewText(translatorNote, "번역 모델에게 주는 용어·말투 지시"),
                onClick = {
                    onOpenSub(
                        EditorSubScreen.TextField(
                            title = "번역가의 노트",
                            hint = "번역 모델에게 주는 지시사항(용어, 말투 등)입니다.",
                            initial = translatorNote,
                            onCommit = { d, v -> CardCodec.setAt(d, CardFields.TRANSLATOR_NOTE, JsonPrimitive(v)) },
                        ),
                    )
                },
            )
        }
        item(key = "e_hideicon") {
            GroupedCardRow(
                index = 6,
                total = 9,
                title = "아이콘 UI 숨기기",
                subtitle = "채팅 화면에서 캐릭터 아이콘을 숨깁니다.",
                trailing = {
                    NamiSwitch(checked = hideChatIcon) { on ->
                        onMutate { d -> CardCodec.setAt(d, CardFields.HIDE_CHAT_ICON, JsonPrimitive(on)) }
                    }
                },
            )
        }
        item(key = "e_utility") {
            GroupedCardRow(
                index = 7,
                total = 9,
                title = "유틸리티 봇",
                subtitle = "페르소나 형식 없는 유틸리티 봇으로 표시합니다.",
                trailing = {
                    NamiSwitch(checked = utilityBot) { on ->
                        onMutate { d -> CardCodec.setAt(d, CardFields.UTILITY_BOT, JsonPrimitive(on)) }
                    }
                },
            )
        }
        item(key = "e_escape") {
            GroupedCardRow(
                index = 8,
                total = 9,
                title = "출력 이스케이프",
                subtitle = "모델 출력의 HTML 태그를 이스케이프합니다.",
                trailing = {
                    NamiSwitch(checked = escapeOutput) { on ->
                        onMutate { d -> CardCodec.setAt(d, CardFields.ESCAPE_OUTPUT, JsonPrimitive(on)) }
                    }
                },
            )
        }
    }
}

private fun previewText(value: String, fallback: String): String {
    val clean = value.replace(Regex("\\s+"), " ").trim()
    return if (clean.isEmpty()) fallback else "${clean.take(60)} (${value.length}자)"
}

@Composable
private fun editorFieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedContainerColor = NamiColors.Card,
    focusedContainerColor = NamiColors.Card,
    unfocusedBorderColor = NamiColors.Line,
    focusedBorderColor = NamiColors.Ink,
)
