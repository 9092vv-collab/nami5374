package space.sgu.next.ui.system

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import space.sgu.next.data.image.CharBlockDefaultsRepository
import space.sgu.next.data.image.ImageBlockType
import space.sgu.next.data.image.ImageGenNames
import space.sgu.next.data.image.ImageGender
import space.sgu.next.data.image.ImageTagBlock
import space.sgu.next.data.image.ImageTemplateRepository
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.settings.SelectChip
import space.sgu.next.ui.theme.NamiColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CharBlockDefaultsScreen(
    defaultsRepository: CharBlockDefaultsRepository,
    templateRepository: ImageTemplateRepository,
    onBack: () -> Unit,
) {
    val state by defaultsRepository.state.collectAsState()
    val templateState by templateRepository.state.collectAsState()
    val scope = rememberCoroutineScope()

    var gender by remember { mutableStateOf(ImageGender.Girl) }
    val draft = remember { mutableStateListOf<ImageTagBlock>() }

    LaunchedEffect(gender, state) {
        draft.clear()
        draft.addAll(state.blocksFor(gender))
    }

    var editingIndex by remember { mutableStateOf<Int?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(notice) {
        if (notice != null) {
            delay(2500)
            notice = null
        }
    }

    BackHandler {
        when {
            showSaveDialog -> showSaveDialog = false
            showAddDialog -> showAddDialog = false
            editingIndex != null -> editingIndex = null
            else -> onBack()
        }
    }

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = "캐릭터 기본 블럭 세팅",
                subtitle = "성별 기본 태그블록 양식 수정 및 프리셋 적용",
                onBack = onBack,
                actions = {
                    IconButton(
                        onClick = {
                            scope.launch {
                                defaultsRepository.resetGenderDefaults(gender)
                                notice = "${gender.label} 기본 양식으로 초기화했어요."
                            }
                        },
                    ) {
                        Icon(Icons.Outlined.RestartAlt, contentDescription = "초기화", tint = NamiColors.Sub)
                    }
                },
            )
        },
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NamiColors.Card)
                    .border(1.dp, NamiColors.Line)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = { showAddDialog = true }) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("블록 추가", color = NamiColors.Ink)
                }
                Button(
                    onClick = { showSaveDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = NamiColors.Card),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("저장 · 프리셋 적용")
                }
            }
        },
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SelectChip(
                    label = "여성 (girl)",
                    selected = gender == ImageGender.Girl,
                    onClick = { gender = ImageGender.Girl },
                )
                SelectChip(
                    label = "남성 (boy)",
                    selected = gender == ImageGender.Boy,
                    onClick = { gender = ImageGender.Boy },
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${draft.size}개 블록",
                    style = MaterialTheme.typography.labelMedium,
                    color = NamiColors.Sub,
                )
            }

            if (notice != null) {
                Text(
                    text = notice!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = NamiColors.Accent,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(draft, key = { idx, b -> "${idx}_${b.path}" }) { idx, block ->
                    val shape = RoundedCornerShape(12.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(NamiColors.Card)
                            .border(1.dp, if (block.enabled) NamiColors.Ink.copy(alpha = 0.25f) else NamiColors.Line, shape)
                            .clickable { editingIndex = idx }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconButton(
                            onClick = { draft[idx] = block.copy(enabled = !block.enabled) },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = if (block.enabled) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                contentDescription = "활성화 토글",
                                tint = if (block.enabled) NamiColors.Accent else NamiColors.Sub,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (block.isFolder) {
                            Icon(Icons.Outlined.Folder, contentDescription = null, tint = NamiColors.Ink, modifier = Modifier.size(18.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = block.path,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (block.enabled) NamiColors.Ink else NamiColors.Sub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val sub = when {
                                block.isFolder -> "폴더"
                                block.text.isNotBlank() -> block.text
                                block.isNegative -> "배제 태그 (비어 있음)"
                                else -> "태그 내용 비어 있음"
                            }
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.bodySmall,
                                color = NamiColors.Sub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (!block.isLockedBase) {
                            IconButton(
                                onClick = { draft.removeAt(idx) },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(Icons.Outlined.Delete, contentDescription = "삭제", tint = NamiColors.Danger, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- Edit Block Dialog ----
    editingIndex?.let { idx ->
        val block = draft.getOrNull(idx)
        if (block != null) {
            var name by remember(idx, block) { mutableStateOf(block.name) }
            var text by remember(idx, block) { mutableStateOf(block.text) }
            var type by remember(idx, block) { mutableStateOf(block.type) }
            var folder by remember(idx, block) { mutableStateOf(block.folder) }
            val folders = draft.filter { it.isFolder }.map { it.name }

            AlertDialog(
                onDismissRequest = { editingIndex = null },
                containerColor = NamiColors.Card,
                title = { Text("블록 수정 · ${block.path}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("이름") },
                            singleLine = true,
                            colors = defaultFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (!block.isFolder) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SelectChip(label = "태그", selected = type == ImageBlockType.Prompt, onClick = { type = ImageBlockType.Prompt })
                                SelectChip(label = "배제 태그", selected = type == ImageBlockType.Negative, onClick = { type = ImageBlockType.Negative })
                            }
                            if (folders.isNotEmpty()) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    SelectChip(label = "바깥", selected = folder == null, onClick = { folder = null })
                                    folders.forEach { f ->
                                        SelectChip(label = f, selected = folder == f, onClick = { folder = f })
                                    }
                                }
                            }
                            OutlinedTextField(
                                value = text,
                                onValueChange = { text = it },
                                label = { Text("기본 태그 내용") },
                                minLines = 3,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                colors = defaultFieldColors(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = name.isNotBlank(),
                        onClick = {
                            val cleanName = name.trim()
                            if (block.isFolder && cleanName != block.name) {
                                // Update children's folder name too
                                for (i in draft.indices) {
                                    if (draft[i].folder != null && ImageGenNames.normalize(draft[i].folder!!) == ImageGenNames.normalize(block.name)) {
                                        draft[i] = draft[i].copy(folder = cleanName)
                                    }
                                }
                            }
                            draft[idx] = block.copy(
                                name = cleanName,
                                type = if (block.isFolder) ImageBlockType.Folder else type,
                                text = if (block.isFolder) "" else text,
                                folder = if (block.isFolder) null else folder,
                            )
                            editingIndex = null
                        },
                    ) { Text("적용", color = NamiColors.Ink) }
                },
                dismissButton = {
                    TextButton(onClick = { editingIndex = null }) { Text("취소", color = NamiColors.Sub) }
                },
            )
        }
    }

    // ---- Add Block Dialog ----
    if (showAddDialog) {
        var name by remember { mutableStateOf("") }
        var text by remember { mutableStateOf("") }
        var type by remember { mutableStateOf(ImageBlockType.Prompt) }
        var folder by remember { mutableStateOf<String?>(null) }
        val folders = draft.filter { it.isFolder }.map { it.name }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = NamiColors.Card,
            title = { Text("기본 블록 · 폴더 추가") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("이름") },
                        singleLine = true,
                        colors = defaultFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SelectChip(label = "태그", selected = type == ImageBlockType.Prompt, onClick = { type = ImageBlockType.Prompt })
                        SelectChip(label = "배제 태그", selected = type == ImageBlockType.Negative, onClick = { type = ImageBlockType.Negative })
                        SelectChip(label = "폴더", selected = type == ImageBlockType.Folder, onClick = { type = ImageBlockType.Folder; folder = null })
                    }
                    if (type != ImageBlockType.Folder && folders.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            SelectChip(label = "바깥", selected = folder == null, onClick = { folder = null })
                            folders.forEach { f ->
                                SelectChip(label = f, selected = folder == f, onClick = { folder = f })
                            }
                        }
                    }
                    if (type != ImageBlockType.Folder) {
                        OutlinedTextField(
                            value = text,
                            onValueChange = { text = it },
                            label = { Text("기본 태그 내용") },
                            minLines = 3,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            colors = defaultFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        draft.add(
                            ImageTagBlock(
                                name = name.trim(),
                                type = type,
                                text = if (type == ImageBlockType.Folder) "" else text,
                                folder = if (type == ImageBlockType.Folder) null else folder,
                                enabled = true,
                            ),
                        )
                        showAddDialog = false
                    },
                ) { Text("추가", color = NamiColors.Ink) }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }

    // ---- Save & Apply to Selected Preset Templates Dialog ----
    if (showSaveDialog) {
        var selectedTemplates by remember { mutableStateOf<Set<String>>(emptySet()) }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = NamiColors.Card,
            title = { Text("${gender.label} 기본 블럭 저장") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "새 캐릭터 기본 양식으로 저장하며, 아래에서 프리셋 템플릿을 선택하면 해당 프리셋의 ${gender.label} 캐릭터 블럭도 자동으로 수정됩니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NamiColors.Sub,
                    )
                    if (templateState.templates.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text("자동 적용할 프리셋 템플릿 (선택)", style = MaterialTheme.typography.labelLarge, color = NamiColors.Ink)
                        templateState.templates.forEach { tpl ->
                            val checked = tpl.id in selectedTemplates
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        selectedTemplates = if (checked) selectedTemplates - tpl.id else selectedTemplates + tpl.id
                                    }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = if (checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                    contentDescription = null,
                                    tint = if (checked) NamiColors.Accent else NamiColors.Sub,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "${tpl.name} (${tpl.presetCount}개)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = NamiColors.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val blocksCopy = draft.toList()
                        val targetTemplates = selectedTemplates.toList()
                        showSaveDialog = false
                        scope.launch {
                            defaultsRepository.saveGenderDefaults(gender, blocksCopy)
                            targetTemplates.forEach { tid ->
                                templateRepository.updateTemplateGenderBlocks(tid, gender, blocksCopy)
                            }
                            notice = if (targetTemplates.isEmpty()) {
                                "${gender.label} 기본 블럭 양식을 저장했어요."
                            } else {
                                "${gender.label} 기본 양식 저장 및 프리셋 ${targetTemplates.size}개 자동 수정 완료!"
                            }
                        }
                    },
                ) { Text("저장", color = NamiColors.Ink) }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }
}

@Composable
private fun defaultFieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedContainerColor = NamiColors.Card,
    focusedContainerColor = NamiColors.Card,
    unfocusedBorderColor = NamiColors.Line,
    focusedBorderColor = NamiColors.Ink,
)
