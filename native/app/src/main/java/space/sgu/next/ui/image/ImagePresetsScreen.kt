package space.sgu.next.ui.image

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import space.sgu.next.core.media.ImageExifInfo
import space.sgu.next.core.media.PngExifReader
import space.sgu.next.core.platform.PlatformBridge
import space.sgu.next.data.image.CompressFormatOption
import space.sgu.next.data.image.CompressScope
import space.sgu.next.data.image.ImageGenDocument
import space.sgu.next.data.image.ImageGenNames
import space.sgu.next.data.image.ImageGenProgress
import space.sgu.next.data.image.ImageGenRepository
import space.sgu.next.data.image.ImagePreset
import space.sgu.next.data.image.ImagePresetSlot
import space.sgu.next.data.image.ImageSizeSpec
import space.sgu.next.data.image.ImageTemplateRepository
import space.sgu.next.data.image.SavedImageTemplate
import space.sgu.next.data.style.ArtStyleConfig
import space.sgu.next.ui.settings.CardPanel
import space.sgu.next.ui.settings.SelectChip
import space.sgu.next.ui.theme.NamiColors
import java.io.File

@Composable
fun rememberDiskImageBitmap(file: File?): ImageBitmap? {
    val path = file?.absolutePath
    val stamp = file?.takeIf { it.exists() }?.lastModified() ?: 0L
    val state by produceState<ImageBitmap?>(initialValue = null, path, stamp) {
        value = if (file == null || !file.exists()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching { BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() }.getOrNull()
            }
        }
    }
    return state
}

@Composable
fun FullscreenImageDialog(
    file: File,
    caption: String? = null,
    artStyle: ArtStyleConfig? = null,
    onDismiss: () -> Unit,
) {
    BackHandler { onDismiss() }
    val bmp = rememberDiskImageBitmap(file)
    val exifKey = "${file.path}:${file.lastModified()}:${file.length()}:${artStyle?.prompt}:${artStyle?.quality}:${artStyle?.negative}"
    val exif by produceState<ImageExifInfo?>(initialValue = null, key1 = exifKey) {
        value = withContext(Dispatchers.IO) { PngExifReader.read(file, artStyle) }
    }
    var showExif by remember(exifKey) { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.9f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                )
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = caption ?: "확대 이미지",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(12.dp)),
                    )
                } else {
                    Text("이미지를 불러올 수 없어요.", color = Color.White)
                }
            }

            val info = exif
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            ) {
                if (!caption.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.65f))
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text(caption, style = MaterialTheme.typography.bodySmall, color = Color.White)
                    }
                }
                if (info != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (showExif) Color.White else Color.White.copy(alpha = 0.16f))
                            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(50))
                            .clickable { showExif = !showExif }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = if (showExif) "EXIF 숨기기" else "EXIF",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (showExif) Color.Black else Color.White,
                        )
                    }
                }
            }

            if (showExif && info != null) {
                val panelShape = RoundedCornerShape(14.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .clip(panelShape)
                        .background(Color(0xE8161618))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), panelShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val metaSummary = buildList {
                        info.seed?.let { add("Seed $it") }
                        info.steps?.let { add("${it} steps") }
                        info.scale?.let { add("CFG ${if (it % 1.0 == 0.0) it.toInt().toString() else it.toString()}") }
                    }.joinToString(" · ")
                    if (metaSummary.isNotBlank()) {
                        Text(
                            text = metaSummary,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    SelectionContainer {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (info.basePrompt.isNotBlank()) {
                                ExifTagRow(label = "베이스", text = info.basePrompt)
                            }
                            info.chars.forEachIndexed { idx, c ->
                                if (c.prompt.isNotBlank()) {
                                    ExifTagRow(label = "캐릭터 ${idx + 1}", text = c.prompt)
                                }
                                if (c.negative.isNotBlank()) {
                                    ExifTagRow(
                                        label = "캐릭터 ${idx + 1} 제외",
                                        text = c.negative,
                                        labelColor = Color(0xFFFFB4AB),
                                    )
                                }
                            }
                            if (info.baseNegative.isNotBlank()) {
                                ExifTagRow(
                                    label = "네거티브",
                                    text = info.baseNegative,
                                    labelColor = Color(0xFFFFB4AB),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExifTagRow(
    label: String,
    text: String,
    labelColor: Color = Color(0xFF93C5FD),
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = labelColor,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = Color.White.copy(alpha = 0.92f),
        )
    }
}

@Composable
fun GenerationProgressBanner(
    progress: ImageGenProgress,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!progress.running && progress.error == null) return
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(shape)
            .background(if (progress.error != null) NamiColors.Danger.copy(alpha = 0.1f) else NamiColors.Card)
            .border(1.dp, if (progress.error != null) NamiColors.Danger else NamiColors.Line, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (progress.running) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = progress.label.ifBlank { "이미지 생성 중..." },
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = NamiColors.Ink,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(onClick = onCancel) {
                    Text("중단", color = NamiColors.Danger)
                }
            }
            if (progress.total > 1) {
                LinearProgressIndicator(
                    progress = { (progress.done.toFloat() / progress.total.coerceAtLeast(1)).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = NamiColors.Accent,
                    trackColor = NamiColors.Line,
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = NamiColors.Accent,
                    trackColor = NamiColors.Line,
                )
            }
        } else if (progress.error != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = progress.error,
                    style = MaterialTheme.typography.bodySmall,
                    color = NamiColors.Danger,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onCancel, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = "닫기", tint = NamiColors.Danger, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ImagePresetsScreen(
    characterId: String,
    doc: ImageGenDocument,
    progress: ImageGenProgress,
    isV5Medium: Boolean,
    repository: ImageGenRepository,
    templateRepository: ImageTemplateRepository,
    artStyle: ArtStyleConfig? = null,
) {
    val scope = rememberCoroutineScope()
    val templateState by templateRepository.state.collectAsState()

    var showTemplateLibrary by remember { mutableStateOf(false) }
    var showImagePicker by remember { mutableStateOf(false) }
    var showCompressDialog by remember { mutableStateOf(false) }
    var zipExporting by remember { mutableStateOf(false) }
    var actionNotice by remember { mutableStateOf<String?>(null) }
    var editingPresetId by remember { mutableStateOf<String?>(null) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showDeleteModeDialog by remember { mutableStateOf(false) }
    var showAddPresetDialog by remember { mutableStateOf(false) }

    val editingPreset = editingPresetId?.let { id -> doc.presets.firstOrNull { it.id == id } }

    if (showImagePicker) {
        BackHandler { showImagePicker = false }
        ImagePickerView(
            characterId = characterId,
            doc = doc,
            progress = progress,
            repository = repository,
            artStyle = artStyle,
            onClose = { showImagePicker = false },
            onEditPreset = { presetId ->
                showImagePicker = false
                editingPresetId = presetId
            },
        )
        return
    }

    if (showTemplateLibrary) {
        BackHandler { showTemplateLibrary = false }
        TemplateLibraryView(
            templates = templateState.templates,
            activeTemplateId = doc.templateId,
            onBack = { showTemplateLibrary = false },
            onApply = { tpl ->
                showTemplateLibrary = false
                selectionMode = false
                selectedIds = emptySet()
                scope.launch { repository.applyTemplate(characterId, tpl) }
            },
            onSaveCurrentToTemplate = { tplId ->
                scope.launch {
                    val data = repository.exportAsTemplateData(doc)
                    templateRepository.saveDocumentToTemplate(tplId, data)
                }
            },
            onToggleFavorite = { tplId -> scope.launch { templateRepository.setFavorite(tplId) } },
            onCreateEmpty = { name, copyCurrent ->
                scope.launch {
                    val data = if (copyCurrent) {
                        repository.exportAsTemplateData(doc)
                    } else {
                        buildJsonObject {
                            put("name", name)
                            put("characters", JsonArray(emptyList()))
                            put("presets", JsonArray(emptyList()))
                        }
                    }
                    templateRepository.addTemplate(name, data)
                }
            },
            onImportJson = { raw -> scope.launch { runCatching { templateRepository.importTemplateJson(raw) } } },
            onRename = { tplId, newName -> scope.launch { templateRepository.renameTemplate(tplId, newName) } },
            onExport = { tpl ->
                val json = templateRepository.exportTemplateJson(tpl)
                PlatformBridge.pickFileToSave?.invoke("프리셋 템플릿 내보내기", "${tpl.name}.json") { file ->
                    if (file != null) {
                        scope.launch(Dispatchers.IO) { runCatching { file.writeText(json) } }
                    }
                }
            },
            onDelete = { tplId -> scope.launch { templateRepository.deleteTemplate(tplId) } },
        )
        return
    }

    if (editingPreset != null) {
        BackHandler { editingPresetId = null }
        PresetDetailEditor(
            characterId = characterId,
            doc = doc,
            preset = editingPreset,
            progress = progress,
            isV5Medium = isV5Medium,
            repository = repository,
            artStyle = artStyle,
            onBack = { editingPresetId = null },
        )
        return
    }

    if (selectionMode || showDeleteModeDialog || showAddPresetDialog) {
        BackHandler {
            when {
                showDeleteModeDialog -> showDeleteModeDialog = false
                showAddPresetDialog -> showAddPresetDialog = false
                selectionMode -> {
                    selectionMode = false
                    selectedIds = emptySet()
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Top bar: either multi-select action bar or template selector bar
        if (selectionMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NamiColors.Card)
                    .border(width = 1.dp, color = NamiColors.Line)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "${selectedIds.size}개 선택됨",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = NamiColors.Ink,
                    modifier = Modifier.weight(1f),
                )
                val allSelected = doc.presets.isNotEmpty() && selectedIds.size == doc.presets.size
                TextButton(
                    onClick = {
                        selectedIds = if (allSelected) emptySet() else doc.presets.map { it.id }.toSet()
                    },
                ) {
                    Text(if (allSelected) "해제" else "전체", color = NamiColors.Ink)
                }
                TextButton(
                    enabled = selectedIds.isNotEmpty() && !progress.running,
                    onClick = {
                        val ordered = doc.presets.filter { it.id in selectedIds }.map { it.id }
                        selectionMode = false
                        selectedIds = emptySet()
                        repository.generatePresetsQueue(characterId, ordered)
                    },
                ) {
                    Text("생성", color = if (selectedIds.isNotEmpty()) NamiColors.Accent else NamiColors.Sub)
                }
                TextButton(
                    enabled = selectedIds.isNotEmpty(),
                    onClick = { showDeleteModeDialog = true },
                ) {
                    Text("삭제", color = if (selectedIds.isNotEmpty()) NamiColors.Danger else NamiColors.Sub)
                }
                IconButton(
                    onClick = {
                        selectionMode = false
                        selectedIds = emptySet()
                    },
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "선택 닫기", tint = NamiColors.Sub)
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val barShape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(barShape)
                        .background(NamiColors.Card)
                        .border(1.dp, NamiColors.Line, barShape)
                        .clickable { showTemplateLibrary = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Outlined.Menu, contentDescription = "템플릿 목록", tint = NamiColors.Ink, modifier = Modifier.size(18.dp))
                    Text(
                        text = doc.templateName?.ifBlank { null } ?: "프리셋 템플릿 불러오기",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = NamiColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${doc.presets.size}개",
                        style = MaterialTheme.typography.labelMedium,
                        color = NamiColors.Sub,
                    )
                }
                if (doc.presets.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            selectionMode = true
                            selectedIds = emptySet()
                        },
                    ) {
                        Icon(Icons.Outlined.SelectAll, contentDescription = "선택 모드", tint = NamiColors.Ink)
                    }
                }
                IconButton(onClick = { showAddPresetDialog = true }) {
                    Icon(Icons.Outlined.Add, contentDescription = "프리셋 추가", tint = NamiColors.Ink)
                }
            }
            if (doc.presets.isNotEmpty()) {
                val totalImages = remember(doc.presets) { doc.presets.sumOf { it.images.size } }
                val totalPicked = remember(doc.presets) { doc.presets.sumOf { p -> p.images.count { it.selected } } }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        enabled = totalImages > 0,
                        onClick = { showImagePicker = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = if (totalPicked > 0) "이미지 선별 ($totalPicked)" else "이미지 선별",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (totalImages > 0) NamiColors.Ink else NamiColors.Sub,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        enabled = totalImages > 0 && !progress.running,
                        onClick = { showCompressDialog = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = "이미지 압축",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (totalImages > 0 && !progress.running) NamiColors.Ink else NamiColors.Sub,
                            maxLines = 1,
                        )
                    }
                    OutlinedButton(
                        enabled = totalPicked > 0 && !zipExporting,
                        onClick = {
                            zipExporting = true
                            actionNotice = null
                            scope.launch {
                                try {
                                    val result = repository.exportSelectedZip(characterId, doc)
                                    if (result.imageCount == 0) {
                                        actionNotice = "선별된 이미지가 없습니다. 이미지 선별에서 먼저 선택해 주세요."
                                        zipExporting = false
                                        return@launch
                                    }
                                    val picker = PlatformBridge.pickFileToSave
                                    if (picker != null) {
                                        picker("선별 이미지 ZIP 저장", result.fileName) { file ->
                                            if (file != null) {
                                                scope.launch(Dispatchers.IO) {
                                                    runCatching { file.writeBytes(result.bytes) }
                                                        .onSuccess {
                                                            actionNotice = "선별 이미지 ${result.imageCount}장 ZIP 저장 완료 (${file.name})"
                                                        }
                                                        .onFailure { err ->
                                                            actionNotice = "ZIP 저장 실패: ${err.message}"
                                                        }
                                                    zipExporting = false
                                                }
                                            } else {
                                                zipExporting = false
                                            }
                                        }
                                    } else {
                                        val exportDir = File(repository.genDir(characterId).parentFile, "exports").apply { mkdirs() }
                                        val outFile = File(exportDir, result.fileName)
                                        withContext(Dispatchers.IO) { outFile.writeBytes(result.bytes) }
                                        actionNotice = "선별 이미지 ${result.imageCount}장 저장됨: ${outFile.name}"
                                        zipExporting = false
                                    }
                                } catch (t: Throwable) {
                                    actionNotice = "ZIP 내보내기 실패: ${t.message}"
                                    zipExporting = false
                                }
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = if (zipExporting) "압축 중..." else "선별 ZIP",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (totalPicked > 0 && !zipExporting) NamiColors.Ink else NamiColors.Sub,
                            maxLines = 1,
                        )
                    }
                }
            }
            if (actionNotice != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(NamiColors.Card)
                        .border(1.dp, NamiColors.Line, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = actionNotice.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = NamiColors.Ink,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { actionNotice = null },
                        modifier = Modifier.size(22.dp),
                    ) {
                        Icon(Icons.Outlined.Close, contentDescription = "알림 닫기", tint = NamiColors.Sub, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        GenerationProgressBanner(
            progress = progress,
            onCancel = { repository.cancelGeneration(characterId) },
        )

        if (doc.presets.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "불러온 프리셋이 없어요.",
                        style = MaterialTheme.typography.titleSmall,
                        color = NamiColors.Ink,
                    )
                    Text(
                        text = "프리셋 템플릿을 불러오면 캐릭터 태그블록만 연결해 감정·포즈 에셋을 한 번에 생성할 수 있어요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NamiColors.Sub,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { showTemplateLibrary = true },
                            colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = NamiColors.Card),
                        ) {
                            Text("프리셋 템플릿 선택")
                        }
                        templateState.favoriteTemplate?.takeIf { it.presetCount > 0 }?.let { fav ->
                            OutlinedButton(onClick = { scope.launch { repository.applyTemplate(characterId, fav) } }) {
                                Text("기본(${fav.name}) 바로 불러오기", color = NamiColors.Ink)
                            }
                        }
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 136.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(doc.presets, key = { it.id }) { preset ->
                    val isSelected = preset.id in selectedIds
                    val previewImg = preset.images.firstOrNull { it.selected } ?: preset.images.lastOrNull()
                    val previewFile = previewImg?.let { repository.imageFile(characterId, it.file) }
                    val bmp = rememberDiskImageBitmap(previewFile)
                    val cardShape = RoundedCornerShape(16.dp)

                    Column(
                        modifier = Modifier
                            .clip(cardShape)
                            .background(NamiColors.Card)
                            .border(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) NamiColors.Accent else NamiColors.Line,
                                shape = cardShape,
                            )
                            .combinedClickable(
                                onClick = {
                                    if (selectionMode) {
                                        selectedIds = if (isSelected) selectedIds - preset.id else selectedIds + preset.id
                                    } else {
                                        editingPresetId = preset.id
                                    }
                                },
                                onLongClick = {
                                    if (!selectionMode) {
                                        selectionMode = true
                                        selectedIds = setOf(preset.id)
                                    } else {
                                        selectedIds = if (isSelected) selectedIds - preset.id else selectedIds + preset.id
                                    }
                                },
                            )
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(NamiColors.SurfaceMuted),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = preset.name,
                                    contentScale = ContentScale.Crop,
                                    alignment = Alignment.TopCenter,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.Image,
                                    contentDescription = null,
                                    tint = NamiColors.Sub.copy(alpha = 0.5f),
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                            if (preset.images.isNotEmpty()) {
                                val pickedCount = preset.images.count { it.selected }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(if (pickedCount > 0) NamiColors.Accent else Color.Black.copy(alpha = 0.6f))
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = if (pickedCount > 0) "✓ $pickedCount/${preset.images.size}" else "${preset.images.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                    )
                                }
                            }
                            if (selectionMode) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(if (isSelected) NamiColors.Accent else Color.Black.copy(alpha = 0.35f))
                                        .border(1.5.dp, Color.White, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (isSelected) {
                                        Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                        Text(
                            text = preset.name.ifBlank { "(이름 없음)" },
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = NamiColors.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (preset.note.isNotBlank()) {
                            Text(
                                text = preset.note,
                                style = MaterialTheme.typography.labelSmall,
                                color = NamiColors.Sub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    // ---- Delete Mode Dialog (Images Only vs Full Preset) ----
    if (showDeleteModeDialog) {
        val targetIds = selectedIds
        val imgCount = doc.presets.filter { it.id in targetIds }.sumOf { it.images.size }
        AlertDialog(
            onDismissRequest = { showDeleteModeDialog = false },
            containerColor = NamiColors.Card,
            title = { Text("선택한 프리셋 삭제 (${targetIds.size}개)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "어떤 방식으로 삭제할까요?",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NamiColors.Ink,
                    )
                    OutlinedButton(
                        onClick = {
                            showDeleteModeDialog = false
                            selectionMode = false
                            selectedIds = emptySet()
                            scope.launch { repository.deletePresetImagesOnly(characterId, targetIds) }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("이미지만 삭제 (${imgCount}장) · 프리셋 설정 유지", color = NamiColors.Ink)
                    }
                    OutlinedButton(
                        onClick = {
                            showDeleteModeDialog = false
                            selectionMode = false
                            selectedIds = emptySet()
                            scope.launch { repository.deletePresets(characterId, targetIds) }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("프리셋 자체 삭제 (이미지 + 프리셋 설정 모두 삭제)", color = NamiColors.Danger)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDeleteModeDialog = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }

    // ---- Add Single Preset Dialog ----
    if (showAddPresetDialog) {
        var presetName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddPresetDialog = false },
            containerColor = NamiColors.Card,
            title = { Text("새 프리셋 추가") },
            text = {
                OutlinedTextField(
                    value = presetName,
                    onValueChange = { presetName = it },
                    label = { Text("프리셋 이름") },
                    placeholder = { Text("예: 기쁨, 놀람, 전투") },
                    singleLine = true,
                    colors = presetFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = presetName.trim().ifEmpty { "프리셋 ${doc.presets.size + 1}" }
                        showAddPresetDialog = false
                        scope.launch {
                            val newId = repository.addPreset(characterId, name)
                            editingPresetId = newId
                        }
                    },
                ) { Text("추가", color = NamiColors.Ink) }
            },
            dismissButton = {
                TextButton(onClick = { showAddPresetDialog = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }

    // ---- Compress Preset Images Dialog ----
    if (showCompressDialog) {
        var format by remember { mutableStateOf(CompressFormatOption.WEBP) }
        var targetScope by remember { mutableStateOf(CompressScope.UNCOMPRESSED) }
        var quality by remember { mutableStateOf(85) }
        var running by remember { mutableStateOf(false) }
        var doneCount by remember { mutableStateOf(0) }
        var totalCount by remember { mutableStateOf(0) }
        val targetCount = remember(doc.presets, targetScope) { repository.countCompressTargets(doc, targetScope) }

        AlertDialog(
            onDismissRequest = { if (!running) showCompressDialog = false },
            containerColor = NamiColors.Card,
            title = { Text("이미지 압축") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "생성된 프리셋 이미지를 WebP/JPEG로 변환해 용량과 .charx 크기를 크게 줄입니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NamiColors.Sub,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("포맷", style = MaterialTheme.typography.labelLarge, color = NamiColors.Ink)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompressFormatOption.entries.forEach { opt ->
                                SelectChip(
                                    label = opt.label,
                                    selected = format == opt,
                                    onClick = { if (!running) format = opt },
                                )
                            }
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("대상 (현재 ${targetCount}장)", style = MaterialTheme.typography.labelLarge, color = NamiColors.Ink)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompressScope.entries.forEach { sc ->
                                SelectChip(
                                    label = sc.label,
                                    selected = targetScope == sc,
                                    onClick = { if (!running) targetScope = sc },
                                )
                            }
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("품질 (${quality}%)", style = MaterialTheme.typography.labelLarge, color = NamiColors.Ink)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(70, 80, 85, 90, 95).forEach { q ->
                                SelectChip(
                                    label = "${q}%",
                                    selected = quality == q,
                                    onClick = { if (!running) quality = q },
                                )
                            }
                        }
                    }
                    if (running) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val frac = if (totalCount > 0) doneCount.toFloat() / totalCount.toFloat() else 0f
                            LinearProgressIndicator(
                                progress = { frac.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                                color = NamiColors.Accent,
                                trackColor = NamiColors.SurfaceMuted,
                            )
                            Text(
                                text = "압축 중... $doneCount / $totalCount",
                                style = MaterialTheme.typography.labelSmall,
                                color = NamiColors.Sub,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !running && targetCount > 0,
                    onClick = {
                        running = true
                        doneCount = 0
                        totalCount = targetCount
                        scope.launch {
                            try {
                                val res = repository.compressPresetImages(
                                    characterId = characterId,
                                    format = format,
                                    quality = quality,
                                    scope = targetScope,
                                ) { done, total ->
                                    doneCount = done
                                    totalCount = total
                                }
                                val savedText = when {
                                    res.savedBytes >= 1024L * 1024L -> String.format("%.1fMB 절감", res.savedBytes / (1024.0 * 1024.0))
                                    res.savedBytes >= 1024L -> "${res.savedBytes / 1024L}KB 절감"
                                    res.savedBytes > 0L -> "${res.savedBytes}B 절감"
                                    else -> "용량 변화 없음"
                                }
                                actionNotice = "${res.converted}장 ${format.ext.uppercase()} 압축 완료 ($savedText)"
                            } catch (t: Throwable) {
                                actionNotice = "이미지 압축 실패: ${t.message}"
                            } finally {
                                running = false
                                showCompressDialog = false
                            }
                        }
                    },
                ) { Text(if (running) "진행 중..." else "압축 시작", color = if (!running && targetCount > 0) NamiColors.Accent else NamiColors.Sub) }
            },
            dismissButton = {
                TextButton(
                    enabled = !running,
                    onClick = { showCompressDialog = false },
                ) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }
}

@Composable
private fun TemplateLibraryView(
    templates: List<SavedImageTemplate>,
    activeTemplateId: String?,
    onBack: () -> Unit,
    onApply: (SavedImageTemplate) -> Unit,
    onSaveCurrentToTemplate: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onCreateEmpty: (String, Boolean) -> Unit,
    onImportJson: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onExport: (SavedImageTemplate) -> Unit,
    onDelete: (String) -> Unit,
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<SavedImageTemplate?>(null) }
    var saveNotice by remember { mutableStateOf<String?>(null) }

    if (showCreateDialog || renameTarget != null) {
        BackHandler {
            if (showCreateDialog) showCreateDialog = false else renameTarget = null
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "뒤로", tint = NamiColors.Ink)
            }
            Text(
                text = "프리셋 템플릿",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = NamiColors.Ink,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = { showCreateDialog = true }) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("새 템플릿", color = NamiColors.Ink)
            }
            if (PlatformBridge.pickFileToOpen != null) {
                OutlinedButton(
                    onClick = {
                        PlatformBridge.pickFileToOpen?.invoke("프리셋 템플릿 JSON 업로드", "*.json") { file ->
                            if (file != null) {
                                runCatching { file.readText() }.getOrNull()?.let(onImportJson)
                            }
                        }
                    },
                ) {
                    Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("업로드", color = NamiColors.Ink)
                }
            }
        }

        if (saveNotice != null) {
            Text(
                text = saveNotice!!,
                style = MaterialTheme.typography.bodySmall,
                color = NamiColors.Accent,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(templates, key = { it.id }) { tpl ->
                val isCurrent = tpl.id == activeTemplateId
                var menuOpen by remember { mutableStateOf(false) }
                val shape = RoundedCornerShape(14.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(NamiColors.Card)
                        .border(if (isCurrent) 1.5.dp else 1.dp, if (isCurrent) NamiColors.Accent else NamiColors.Line, shape)
                        .clickable { onApply(tpl) }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = { onToggleFavorite(tpl.id) }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = if (tpl.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            contentDescription = "기본 즐겨찾기",
                            tint = if (tpl.favorite) Color(0xFFF59E0B) else NamiColors.Sub,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tpl.name,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = NamiColors.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "프리셋 ${tpl.presetCount}개" +
                                (if (tpl.isBuiltIn) " · 내장" else "") +
                                (if (isCurrent) " · 열림" else ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isCurrent) NamiColors.Accent else NamiColors.Sub,
                        )
                    }
                    if (isCurrent) {
                        OutlinedButton(
                            onClick = {
                                onSaveCurrentToTemplate(tpl.id)
                                saveNotice = "'${tpl.name}'에 현재 상태를 저장(반영)했어요."
                            },
                        ) {
                            Text("저장(반영)", color = NamiColors.Ink)
                        }
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "더보기", tint = NamiColors.Sub)
                        }
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                            containerColor = NamiColors.Card,
                        ) {
                            DropdownMenuItem(
                                text = { Text("이 템플릿 열기") },
                                onClick = { menuOpen = false; onApply(tpl) },
                            )
                            DropdownMenuItem(
                                text = { Text("현재 상태 여기에 저장(반영)") },
                                onClick = {
                                    menuOpen = false
                                    onSaveCurrentToTemplate(tpl.id)
                                    saveNotice = "'${tpl.name}'에 현재 상태를 저장(반영)했어요."
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("이름 변경") },
                                onClick = { menuOpen = false; renameTarget = tpl },
                            )
                            if (PlatformBridge.pickFileToSave != null) {
                                DropdownMenuItem(
                                    text = { Text("JSON 내보내기") },
                                    onClick = { menuOpen = false; onExport(tpl) },
                                )
                            }
                            if (!tpl.isBuiltIn) {
                                DropdownMenuItem(
                                    text = { Text("삭제", color = NamiColors.Danger) },
                                    onClick = { menuOpen = false; onDelete(tpl.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        var copyCurrent by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = NamiColors.Card,
            title = { Text("새 프리셋 템플릿") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("템플릿 이름") },
                        singleLine = true,
                        colors = presetFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { copyCurrent = !copyCurrent }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (copyCurrent) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                            contentDescription = null,
                            tint = if (copyCurrent) NamiColors.Accent else NamiColors.Sub,
                            modifier = Modifier.size(18.dp),
                        )
                        Text("현재 열린 캐릭터 · 프리셋 상태로 저장", style = MaterialTheme.typography.bodyMedium, color = NamiColors.Ink)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        val clean = name.trim()
                        val copy = copyCurrent
                        showCreateDialog = false
                        onCreateEmpty(clean, copy)
                        saveNotice = "'$clean' 템플릿을 생성했어요."
                    },
                ) { Text("생성", color = NamiColors.Ink) }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }

    renameTarget?.let { target ->
        var name by remember(target) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = NamiColors.Card,
            title = { Text("템플릿 이름 변경") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    colors = presetFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        val clean = name.trim()
                        renameTarget = null
                        onRename(target.id, clean)
                    },
                ) { Text("저장", color = NamiColors.Ink) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetDetailEditor(
    characterId: String,
    doc: ImageGenDocument,
    preset: ImagePreset,
    progress: ImageGenProgress,
    isV5Medium: Boolean,
    repository: ImageGenRepository,
    artStyle: ArtStyleConfig? = null,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var zoomedFile by remember { mutableStateOf<File?>(null) }
    var replacingSlot by remember { mutableStateOf<ImagePresetSlot?>(null) }
    var showAddSlotDialog by remember { mutableStateOf(false) }
    var showEditMetaDialog by remember { mutableStateOf(false) }

    if (zoomedFile != null || replacingSlot != null || showAddSlotDialog || showEditMetaDialog) {
        BackHandler {
            when {
                zoomedFile != null -> zoomedFile = null
                replacingSlot != null -> replacingSlot = null
                showAddSlotDialog -> showAddSlotDialog = false
                showEditMetaDialog -> showEditMetaDialog = false
            }
        }
    }

    var noteField by remember(preset.id) { mutableStateOf(TextFieldValue(preset.note)) }
    var lastSyncedNote by remember(preset.id) { mutableStateOf(preset.note) }
    LaunchedEffect(preset.id, preset.note) {
        if (preset.note != lastSyncedNote && noteField.composition == null) {
            noteField = TextFieldValue(preset.note, TextRange(preset.note.length))
            lastSyncedNote = preset.note
        }
    }
    LaunchedEffect(preset.id, noteField.text, noteField.composition) {
        if (noteField.composition != null) return@LaunchedEffect
        val sanitized = ImagePreset.sanitizeNote(noteField.text)
        if (sanitized == lastSyncedNote) return@LaunchedEffect
        delay(400)
        lastSyncedNote = sanitized
        repository.updatePresetMeta(characterId, preset.id, note = sanitized)
    }

    var assetPromptField by remember(preset.id) { mutableStateOf(TextFieldValue(preset.assetPrompt)) }
    var lastSyncedAssetPrompt by remember(preset.id) { mutableStateOf(preset.assetPrompt) }
    LaunchedEffect(preset.id, preset.assetPrompt) {
        if (preset.assetPrompt != lastSyncedAssetPrompt && assetPromptField.composition == null) {
            assetPromptField = TextFieldValue(preset.assetPrompt, TextRange(preset.assetPrompt.length))
            lastSyncedAssetPrompt = preset.assetPrompt
        }
    }
    LaunchedEffect(preset.id, assetPromptField.text, assetPromptField.composition) {
        if (assetPromptField.composition != null) return@LaunchedEffect
        val cur = assetPromptField.text
        if (cur == lastSyncedAssetPrompt) return@LaunchedEffect
        delay(350)
        lastSyncedAssetPrompt = cur
        repository.updatePresetMeta(characterId, preset.id, assetPrompt = cur)
    }

    var assetNegativeField by remember(preset.id) { mutableStateOf(TextFieldValue(preset.assetNegative)) }
    var lastSyncedAssetNegative by remember(preset.id) { mutableStateOf(preset.assetNegative) }
    LaunchedEffect(preset.id, preset.assetNegative) {
        if (preset.assetNegative != lastSyncedAssetNegative && assetNegativeField.composition == null) {
            assetNegativeField = TextFieldValue(preset.assetNegative, TextRange(preset.assetNegative.length))
            lastSyncedAssetNegative = preset.assetNegative
        }
    }
    LaunchedEffect(preset.id, assetNegativeField.text, assetNegativeField.composition) {
        if (assetNegativeField.composition != null) return@LaunchedEffect
        val cur = assetNegativeField.text
        if (cur == lastSyncedAssetNegative) return@LaunchedEffect
        delay(350)
        lastSyncedAssetNegative = cur
        repository.updatePresetMeta(characterId, preset.id, assetNegative = cur)
    }

    suspend fun flushAllPending() {
        val cleanNote = ImagePreset.sanitizeNote(noteField.text)
        val noteDiff = if (cleanNote != lastSyncedNote) cleanNote else null
        val promptDiff = if (assetPromptField.text != lastSyncedAssetPrompt) assetPromptField.text else null
        val negDiff = if (assetNegativeField.text != lastSyncedAssetNegative) assetNegativeField.text else null
        if (noteDiff != null || promptDiff != null || negDiff != null) {
            if (noteDiff != null) lastSyncedNote = noteDiff
            if (promptDiff != null) lastSyncedAssetPrompt = promptDiff
            if (negDiff != null) lastSyncedAssetNegative = negDiff
            repository.updatePresetMeta(
                characterId = characterId,
                presetId = preset.id,
                note = noteDiff,
                assetPrompt = promptDiff,
                assetNegative = negDiff,
            )
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = { scope.launch { flushAllPending(); onBack() } }) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "프리셋 목록으로", tint = NamiColors.Ink)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { showEditMetaDialog = true },
            ) {
                Text(
                    text = preset.name,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = NamiColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${preset.imageType} · ${(preset.size ?: ImageSizeSpec.Portrait).label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = NamiColors.Sub,
                )
            }
            TextButton(onClick = { showEditMetaDialog = true }) {
                Text("정보 수정", color = NamiColors.Sub)
            }
        }

        GenerationProgressBanner(
            progress = progress,
            onCancel = { repository.cancelGeneration(characterId) },
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Generated images strip
            if (preset.images.isNotEmpty()) {
                item(key = "preset_images") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        preset.images.forEach { img ->
                            val file = repository.imageFile(characterId, img.file)
                            val bmp = rememberDiskImageBitmap(file)
                            val shape = RoundedCornerShape(12.dp)
                            Column(
                                modifier = Modifier
                                    .width(116.dp)
                                    .clip(shape)
                                    .background(NamiColors.Card)
                                    .border(if (img.selected) 2.dp else 1.dp, if (img.selected) NamiColors.Accent else NamiColors.Line, shape)
                                    .padding(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(132.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(NamiColors.SurfaceMuted)
                                        .clickable { zoomedFile = file },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp,
                                            contentDescription = preset.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    IconButton(
                                        onClick = { scope.launch { repository.togglePresetImageSelected(characterId, preset.id, img.id) } },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (img.selected) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                            contentDescription = "봇 적용",
                                            tint = if (img.selected) NamiColors.Accent else NamiColors.Sub,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = { scope.launch { repository.deletePresetImage(characterId, preset.id, img.id) } },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "이미지 삭제", tint = NamiColors.Danger, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Character slots
            items(preset.chars, key = { it.slotId }) { slot ->
                PresetSlotCard(
                    slot = slot,
                    allSlots = preset.chars,
                    doc = doc,
                    isV5Medium = isV5Medium,
                    onSwapCharacter = { replacingSlot = slot },
                    onRemoveSlot = { scope.launch { repository.removePresetSlot(characterId, preset.id, slot.slotId) } },
                    onToggleBlock = { path ->
                        scope.launch { repository.togglePresetSlotBlock(characterId, preset.id, slot.slotId, path) }
                    },
                    onSetPos = { mode, col, row ->
                        scope.launch { repository.setPresetSlotPos(characterId, preset.id, slot.slotId, mode, col, row) }
                    },
                    onUpdatePrompt = { p, n ->
                        scope.launch { repository.updatePresetSlotPrompt(characterId, preset.id, slot.slotId, p, n) }
                    },
                )
            }

            item(key = "add_slot") {
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                    OutlinedButton(
                        onClick = { showAddSlotDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("캐릭터 추가", color = NamiColors.Ink)
                    }
                }
            }

            // Shared Asset Prompt & Negative
            item(key = "asset_prompts") {
                CardPanel {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "장면 참조 (한글/영어 · 생성 미포함)",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = NamiColors.Ink,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${noteField.text.length}/${ImagePreset.MAX_NOTE_LENGTH}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (noteField.text.length >= ImagePreset.MAX_NOTE_LENGTH) NamiColors.Danger else NamiColors.Sub,
                        )
                    }
                    OutlinedTextField(
                        value = noteField,
                        onValueChange = { next ->
                            noteField = if (next.composition != null) {
                                next
                            } else {
                                val clean = next.text.replace('\r', ' ').replace('\n', ' ').take(ImagePreset.MAX_NOTE_LENGTH)
                                if (clean == next.text) {
                                    next
                                } else {
                                    next.copy(
                                        text = clean,
                                        selection = TextRange(
                                            next.selection.start.coerceAtMost(clean.length),
                                            next.selection.end.coerceAtMost(clean.length),
                                        ),
                                    )
                                }
                            }
                        },
                        placeholder = { Text("짧은 장면 설명 (예: 비 오는 날 수줍은 미소 / shy smile in rain)") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        colors = presetFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { state ->
                                if (!state.isFocused) {
                                    scope.launch { flushAllPending() }
                                }
                            },
                    )
                    Text(
                        text = "에셋 프롬프트 (공통 · 그림체 뒤에 붙음)",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = NamiColors.Ink,
                    )
                    OutlinedTextField(
                        value = assetPromptField,
                        onValueChange = { assetPromptField = it },
                        placeholder = { Text("배경, 구도, 공통 분위기 태그") },
                        minLines = 2,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        colors = presetFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { state ->
                                if (!state.isFocused) {
                                    scope.launch { flushAllPending() }
                                }
                            },
                    )
                    Text(
                        text = if (isV5Medium) "에셋 네거티브 (V5M 모델에서는 미적용)" else "에셋 네거티브",
                        style = MaterialTheme.typography.labelLarge,
                        color = NamiColors.Sub,
                    )
                    OutlinedTextField(
                        value = assetNegativeField,
                        onValueChange = { assetNegativeField = it },
                        enabled = !isV5Medium,
                        placeholder = { Text("공통 제외 태그") },
                        minLines = 2,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        colors = presetFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { state ->
                                if (!state.isFocused) {
                                    scope.launch { flushAllPending() }
                                }
                            },
                    )
                }
            }
        }

        // Bottom generate bar
        HorizontalDivider(color = NamiColors.Line)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(NamiColors.Card)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = { scope.launch { repository.toggleSeedFixed(characterId) } },
            ) {
                Icon(
                    imageVector = if (doc.seedFixed) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (doc.seedFixed) "시드 고정" else "시드 랜덤",
                    color = NamiColors.Ink,
                )
            }
            Button(
                enabled = !progress.running,
                onClick = {
                    scope.launch {
                        flushAllPending()
                        repository.generatePresetsQueue(characterId, listOf(preset.id))
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = NamiColors.Card),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (progress.running) "생성 중..." else "이미지 생성")
            }
        }
    }

    zoomedFile?.let { f ->
        FullscreenImageDialog(file = f, caption = preset.name, artStyle = artStyle, onDismiss = { zoomedFile = null })
    }

    // Same-gender character swap dialog
    replacingSlot?.let { slot ->
        val sameGender = doc.characters.filter { it.gender == slot.gender }
        AlertDialog(
            onDismissRequest = { replacingSlot = null },
            containerColor = NamiColors.Card,
            title = { Text("캐릭터 변경 (${slot.gender.label})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "같은 성별(${slot.gender.label})의 다른 캐릭터로 교체합니다. 기존 블록·위치·캐릭터 프롬프트는 그대로 유지돼요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NamiColors.Sub,
                    )
                    TextButton(
                        onClick = {
                            replacingSlot = null
                            scope.launch { repository.replacePresetSlotCharacter(characterId, preset.id, slot.slotId, null) }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("빈 자리로 비워 두기", color = NamiColors.Sub) }
                    sameGender.forEach { c ->
                        TextButton(
                            onClick = {
                                replacingSlot = null
                                scope.launch { repository.replacePresetSlotCharacter(characterId, preset.id, slot.slotId, c.id) }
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

    // Add character slot dialog
    if (showAddSlotDialog) {
        AlertDialog(
            onDismissRequest = { showAddSlotDialog = false },
            containerColor = NamiColors.Card,
            title = { Text("프리셋에 캐릭터 추가") },
            text = {
                if (doc.characters.isEmpty()) {
                    Text("먼저 기본 탭에서 이미지 캐릭터를 추가해 주세요.", color = NamiColors.Sub)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        doc.characters.forEach { c ->
                            TextButton(
                                onClick = {
                                    showAddSlotDialog = false
                                    scope.launch { repository.addPresetSlot(characterId, preset.id, c.id) }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("${c.name} (${c.gender.label} · ${c.id})", color = NamiColors.Ink)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAddSlotDialog = false }) { Text("닫기", color = NamiColors.Sub) }
            },
        )
    }

    // Edit preset meta dialog (name / imageType / size)
    if (showEditMetaDialog) {
        var nameInput by remember(preset) { mutableStateOf(preset.name) }
        var typeInput by remember(preset) { mutableStateOf(preset.imageType) }
        var sizeInput by remember(preset) { mutableStateOf(preset.size ?: ImageSizeSpec.Portrait) }
        AlertDialog(
            onDismissRequest = { showEditMetaDialog = false },
            containerColor = NamiColors.Card,
            title = { Text("프리셋 정보 수정") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("이름") },
                        singleLine = true,
                        colors = presetFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("이미지 종류", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("asset" to "에셋", "icon" to "아이콘", "bg" to "배경").forEach { (k, label) ->
                            SelectChip(label = label, selected = typeInput == k, onClick = { typeInput = k })
                        }
                    }
                    Text("해상도", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(ImageSizeSpec.Portrait, ImageSizeSpec.Square, ImageSizeSpec.Landscape).forEach { sp ->
                            SelectChip(label = sp.label, selected = sizeInput.kind == sp.kind, onClick = { sizeInput = sp })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEditMetaDialog = false
                        scope.launch {
                            repository.updatePresetMeta(
                                characterId = characterId,
                                presetId = preset.id,
                                name = nameInput,
                                imageType = typeInput,
                                size = sizeInput,
                            )
                        }
                    },
                ) { Text("저장", color = NamiColors.Ink) }
            },
            dismissButton = {
                TextButton(onClick = { showEditMetaDialog = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetSlotCard(
    slot: ImagePresetSlot,
    allSlots: List<ImagePresetSlot>,
    doc: ImageGenDocument,
    isV5Medium: Boolean,
    onSwapCharacter: () -> Unit,
    onRemoveSlot: () -> Unit,
    onToggleBlock: (String) -> Unit,
    onSetPos: (String, Int, Int) -> Unit,
    onUpdatePrompt: (String?, String?) -> Unit,
) {
    val linked = slot.characterId?.let { id -> doc.characters.firstOrNull { it.id == id } }
    val activeNorms = remember(slot.blocks) { slot.blocks.map(ImageGenNames::normalizePath).toSet() }

    var charPrompt by remember(slot.slotId, slot.prompt) { mutableStateOf(slot.prompt) }
    var charNegative by remember(slot.slotId, slot.negative) { mutableStateOf(slot.negative) }

    CardPanel {
        // Slot header
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (linked != null) {
                        "${linked.name} (${slot.gender.label})"
                    } else {
                        "빈 자리 · ${slot.gender.label} (비었음)"
                    },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (linked != null) NamiColors.Ink else NamiColors.Danger,
                )
                if (linked == null) {
                    Text(
                        text = "캐릭터가 삭제되었지만 블록 ON/OFF와 캐릭터 프롬프트는 그대로 보존됩니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NamiColors.Sub,
                    )
                }
            }
            TextButton(onClick = onSwapCharacter) {
                Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("캐릭터 변경", color = NamiColors.Ink)
            }
            IconButton(onClick = onRemoveSlot, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.Close, contentDescription = "슬롯 제거", tint = NamiColors.Sub, modifier = Modifier.size(18.dp))
            }
        }

        // Tag blocks: top-level blocks + dynamic 상반신/하반신 bound to active outfit folder
        // (탈의) always has top priority over clothed 상반신/하반신.
        val undressTop = remember(slot.blocks) { slot.blocks.any(ImageGenRepository::isUndressedTop) }
        val undressBot = remember(slot.blocks) { slot.blocks.any(ImageGenRepository::isUndressedBottom) }
        val hasClothedTop = remember(slot.blocks) { slot.blocks.any(ImageGenRepository::isClothedTop) }
        val hasClothedBot = remember(slot.blocks) { slot.blocks.any(ImageGenRepository::isClothedBottom) }
        val activeOutfitName = remember(linked) {
            linked?.topLevelBlocks()?.firstOrNull { it.isFolder && it.enabled }?.name
                ?: linked?.topLevelBlocks()?.firstOrNull { it.isFolder && ImageGenNames.normalize(it.name) == "기본의상" }?.name
                ?: linked?.topLevelBlocks()?.firstOrNull { it.isFolder }?.name
        }

        val displayBlocks: List<Pair<String, String>> = remember(linked, slot.gender, slot.blocks, activeOutfitName) {
            if (linked != null) {
                val topLevel = linked.topLevelBlocks()
                    .filterNot { it.isFolder || ImageGenRepository.isClothedTop(it.path) || ImageGenRepository.isClothedBottom(it.path) }
                    .map { b -> b.path to b.path }
                val outfitSuffix = activeOutfitName?.let { " ($it)" }.orEmpty()
                val outfitSlots = if (activeOutfitName != null) {
                    listOf("상반신" to "상반신$outfitSuffix", "하반신" to "하반신$outfitSuffix")
                } else {
                    emptyList()
                }
                topLevel + outfitSlots
            } else {
                val baseTop = ImageGenNames.defaultBlocksFor(slot.gender)
                    .filter { !it.isFolder && it.folder.isNullOrBlank() }
                    .map { b -> b.path to "${b.name}(비었음)" }
                val outfitSlots = listOf("상반신" to "상반신(비었음)", "하반신" to "하반신(비었음)")
                val known = (baseTop + outfitSlots).map { ImageGenNames.normalizePath(it.first) }.toSet()
                val extras = slot.blocks
                    .filterNot {
                        ImageGenNames.normalizePath(it) in known ||
                            ImageGenRepository.isClothedTop(it) ||
                            ImageGenRepository.isClothedBottom(it)
                    }
                    .map { it to "$it(비었음)" }
                baseTop + outfitSlots + extras
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            displayBlocks.forEach { (path, label) ->
                val isOn = when {
                    path == "상반신" -> hasClothedTop && !undressTop
                    path == "하반신" -> hasClothedBot && !undressBot
                    else -> ImageGenNames.normalizePath(path) in activeNorms
                }
                SelectChip(
                    label = label,
                    selected = isOn,
                    onClick = { onToggleBlock(path) },
                )
            }
        }

        // Position (AI's choice vs Custom 5x5 grid)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("위치", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
            SelectChip(
                label = "AI's choice",
                selected = slot.pos.mode != "custom",
                onClick = { onSetPos("auto", 0, 0) },
            )
            SelectChip(
                label = "Custom",
                selected = slot.pos.mode == "custom",
                onClick = { onSetPos("custom", slot.pos.col.coerceIn(0, 4), slot.pos.row.coerceIn(0, 4)) },
            )
        }

        if (slot.pos.mode == "custom") {
            val occupiedByOthers = remember(allSlots, slot.slotId) {
                allSlots
                    .filter { it.slotId != slot.slotId && it.pos.mode == "custom" }
                    .map { it.pos.col.coerceIn(0, 4) to it.pos.row.coerceIn(0, 4) }
                    .toSet()
            }
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(NamiColors.SurfaceMuted)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (r in 0..4) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (c in 0..4) {
                            val isMine = slot.pos.col == c && slot.pos.row == r
                            val isOther = (c to r) in occupiedByOthers
                            val cellShape = RoundedCornerShape(6.dp)
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(cellShape)
                                    .background(
                                        when {
                                            isMine -> NamiColors.Accent
                                            isOther -> NamiColors.Line
                                            else -> NamiColors.Card
                                        },
                                    )
                                    .border(1.dp, if (isMine) NamiColors.Accent else NamiColors.Line, cellShape)
                                    .clickable(enabled = !isOther) { onSetPos("custom", c, r) },
                                contentAlignment = Alignment.Center,
                            ) {
                                when {
                                    isMine -> Text("●", color = Color.White, style = MaterialTheme.typography.labelSmall)
                                    isOther -> Text("×", color = NamiColors.Sub, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Character Prompt & Negative
        OutlinedTextField(
            value = charPrompt,
            onValueChange = {
                charPrompt = it
                onUpdatePrompt(it, null)
            },
            label = { Text("캐릭터 프롬프트 (동작 · 표정)") },
            minLines = 2,
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            colors = presetFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = charNegative,
            onValueChange = {
                charNegative = it
                onUpdatePrompt(null, it)
            },
            enabled = !isV5Medium,
            label = { Text(if (isV5Medium) "캐릭터 네거티브 (V5M 미적용)" else "캐릭터 네거티브") },
            minLines = 1,
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            colors = presetFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun presetFieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedContainerColor = NamiColors.Card,
    focusedContainerColor = NamiColors.Card,
    unfocusedBorderColor = NamiColors.Line,
    focusedBorderColor = NamiColors.Ink,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImagePickerView(
    characterId: String,
    doc: ImageGenDocument,
    progress: ImageGenProgress,
    repository: ImageGenRepository,
    artStyle: ArtStyleConfig?,
    onClose: () -> Unit,
    onEditPreset: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var pickedMap by remember(characterId) {
        mutableStateOf(
            buildMap {
                for (p in doc.presets) {
                    for (im in p.images) put(im.id, im.selected)
                }
            },
        )
    }
    var scalePct by remember { mutableStateOf(100) }
    var onlyUnpicked by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var zoomedInfo by remember { mutableStateOf<Pair<File, String>?>(null) }

    if (zoomedInfo != null) {
        BackHandler { zoomedInfo = null }
    }

    val presetsWithImages = remember(doc.presets) { doc.presets.filter { it.images.isNotEmpty() } }
    val allImageIds = remember(presetsWithImages) { presetsWithImages.flatMap { p -> p.images.map { it.id } } }
    val selectedCount = allImageIds.count { id -> pickedMap[id] ?: false }
    val allSelected = allImageIds.isNotEmpty() && selectedCount == allImageIds.size

    val visiblePresets = remember(presetsWithImages, pickedMap, onlyUnpicked) {
        if (!onlyUnpicked) presetsWithImages
        else presetsWithImages.filter { p -> p.images.none { im -> pickedMap[im.id] ?: im.selected } }
    }

    fun saveAndThen(after: () -> Unit) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                repository.applyImageSelections(characterId, pickedMap)
            } finally {
                saving = false
            }
            after()
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(NamiColors.Bg)) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(NamiColors.Card)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Outlined.Close, contentDescription = "닫기", tint = NamiColors.Ink)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "이미지 선별",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = NamiColors.Ink,
                )
                Text(
                    text = "RisuAI 추가 에셋 반영 · ${selectedCount}장 선택",
                    style = MaterialTheme.typography.bodySmall,
                    color = NamiColors.Sub,
                )
            }
            OutlinedButton(
                enabled = allImageIds.isNotEmpty(),
                onClick = {
                    val target = !allSelected
                    pickedMap = allImageIds.associateWith { target }
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = if (allSelected) "전체 해제" else "전체 선택",
                    style = MaterialTheme.typography.labelMedium,
                    color = NamiColors.Ink,
                )
            }
            Button(
                enabled = !saving,
                onClick = { saveAndThen(onClose) },
                colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = NamiColors.Card),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(if (saving) "적용 중..." else "완료", style = MaterialTheme.typography.labelLarge)
            }
        }
        HorizontalDivider(color = NamiColors.Line)

        // Sub-toolbar: scale & filter
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(NamiColors.Card)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("크기", style = MaterialTheme.typography.labelMedium, color = NamiColors.Sub)
            OutlinedButton(
                enabled = scalePct > 60,
                onClick = { scalePct = (scalePct - 20).coerceAtLeast(60) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                modifier = Modifier.height(30.dp),
            ) { Text("-", color = NamiColors.Ink) }
            Text("${scalePct}%", style = MaterialTheme.typography.labelMedium, color = NamiColors.Ink)
            OutlinedButton(
                enabled = scalePct < 200,
                onClick = { scalePct = (scalePct + 20).coerceAtMost(200) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                modifier = Modifier.height(30.dp),
            ) { Text("+", color = NamiColors.Ink) }
            Spacer(Modifier.weight(1f))
            SelectChip(
                label = "미선별만 보기",
                selected = onlyUnpicked,
                onClick = { onlyUnpicked = !onlyUnpicked },
            )
        }
        HorizontalDivider(color = NamiColors.Line)

        GenerationProgressBanner(
            progress = progress,
            onCancel = { repository.cancelGeneration(characterId) },
        )

        if (visiblePresets.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (onlyUnpicked) "모든 프리셋에 선별된 이미지가 있어요!" else "선별할 생성 이미지가 없어요.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NamiColors.Sub,
                )
            }
        } else {
            val cardWidth = (148f * scalePct / 100f).dp
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(visiblePresets, key = { it.id }) { preset ->
                    val pickedInPreset = preset.images.filter { im -> pickedMap[im.id] ?: im.selected }
                    val baseAssetName = preset.imageName.trim().ifBlank { preset.name.trim() }.ifBlank { preset.id }
                    val spec = preset.size ?: ImageSizeSpec.Portrait
                    val ratio = (spec.width.toFloat() / spec.height.toFloat()).coerceIn(0.55f, 1.8f)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(NamiColors.Card)
                            .border(1.dp, NamiColors.Line, RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // Preset section header
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = preset.name.ifBlank { "(이름 없음)" },
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = NamiColors.Ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${pickedInPreset.size}/${preset.images.size}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (pickedInPreset.isNotEmpty()) NamiColors.Accent else NamiColors.Sub,
                                    )
                                }
                                if (preset.note.isNotBlank()) {
                                    Text(
                                        text = preset.note,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = NamiColors.Sub,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            OutlinedButton(
                                enabled = !progress.running,
                                onClick = { repository.generatePresetsQueue(characterId, listOf(preset.id)) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(30.dp),
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(14.dp), tint = NamiColors.Ink)
                                Spacer(Modifier.width(3.dp))
                                Text("생성", style = MaterialTheme.typography.labelSmall, color = NamiColors.Ink)
                            }
                            IconButton(
                                onClick = { saveAndThen { onEditPreset(preset.id) } },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(Icons.Outlined.Edit, contentDescription = "프리셋 편집", tint = NamiColors.Sub, modifier = Modifier.size(16.dp))
                            }
                        }

                        // Images grid
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            preset.images.forEach { img ->
                                val isPicked = pickedMap[img.id] ?: img.selected
                                val pickedIdx = if (isPicked) pickedInPreset.indexOfFirst { it.id == img.id } else -1
                                val reflectedAssetName = when {
                                    !isPicked || pickedIdx < 0 -> null
                                    pickedInPreset.size == 1 -> baseAssetName
                                    else -> "${baseAssetName}_${pickedIdx + 1}"
                                }
                                val file = repository.imageFile(characterId, img.file)
                                val bmp = rememberDiskImageBitmap(file)
                                val cardShape = RoundedCornerShape(12.dp)

                                Column(
                                    modifier = Modifier
                                        .width(cardWidth)
                                        .clip(cardShape)
                                        .background(NamiColors.SurfaceMuted)
                                        .border(
                                            width = if (isPicked) 2.5.dp else 1.dp,
                                            color = if (isPicked) NamiColors.Accent else NamiColors.Line,
                                            shape = cardShape,
                                        )
                                        .clickable {
                                            pickedMap = pickedMap + (img.id to !isPicked)
                                        },
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(ratio),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (bmp != null) {
                                            Image(
                                                bitmap = bmp,
                                                contentDescription = preset.name,
                                                contentScale = ContentScale.Crop,
                                                alignment = Alignment.TopCenter,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                        // Top-right selection indicator
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(6.dp)
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(if (isPicked) NamiColors.Accent else Color.Black.copy(alpha = 0.45f))
                                                .border(1.5.dp, Color.White, CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (isPicked) {
                                                Icon(
                                                    imageVector = Icons.Filled.Check,
                                                    contentDescription = "선별됨",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(15.dp),
                                                )
                                            }
                                        }
                                        // Bottom-right quick actions (zoom / delete)
                                        Row(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(5.dp),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(26.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.Black.copy(alpha = 0.55f))
                                                    .clickable { zoomedInfo = file to preset.name },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.ZoomIn,
                                                    contentDescription = "원본 확대",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(15.dp),
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .size(26.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.Black.copy(alpha = 0.55f))
                                                    .clickable {
                                                        pickedMap = pickedMap - img.id
                                                        scope.launch { repository.deletePresetImage(characterId, preset.id, img.id) }
                                                    },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Delete,
                                                    contentDescription = "이미지 삭제",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(15.dp),
                                                )
                                            }
                                        }
                                    }
                                    if (reflectedAssetName != null) {
                                        Text(
                                            text = reflectedAssetName,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(NamiColors.Accent)
                                                .padding(horizontal = 6.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    zoomedInfo?.let { (file, caption) ->
        FullscreenImageDialog(
            file = file,
            caption = caption,
            artStyle = artStyle,
            onDismiss = { zoomedInfo = null },
        )
    }
}

