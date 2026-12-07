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
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.StarBorder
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import space.sgu.next.core.platform.PlatformBridge
import space.sgu.next.core.storage.AtomicFileStore
import space.sgu.next.data.preset.BuiltinPromptsRepository
import space.sgu.next.data.preset.PromptBlock
import space.sgu.next.data.preset.PromptBlockRole
import space.sgu.next.data.preset.PromptBlockType
import space.sgu.next.data.preset.PromptPresetRepository
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.components.SectionHeader
import space.sgu.next.ui.settings.CardPanel
import space.sgu.next.ui.settings.NamiSwitch
import space.sgu.next.ui.settings.SelectChip
import space.sgu.next.ui.theme.NamiColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PromptPresetsScreen(
    repository: PromptPresetRepository,
    onOpenBlocks: (String) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val state by repository.state.collectAsState()
    val scope = rememberCoroutineScope()

    var selectedId by rememberSaveable { mutableStateOf(state.activePresetId) }
    val selectedPreset = state.presets.firstOrNull { it.id == selectedId } ?: state.presets.firstOrNull()

    var statusMsg by remember { mutableStateOf<String?>(null) }
    var renameDialog by remember { mutableStateOf(false) }
    var renameInput by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = "프롬프트 프리셋",
                subtitle = "시스템 · 유저 · 봇(프리필) 역할 기반 블록 프리셋",
                onBack = onBack,
            )
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = pad.calculateTopPadding()),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            item(key = "sec_list") { SectionHeader("프리셋 목록 (${state.presets.size}개)") }

            itemsIndexed(state.presets, key = { _, p -> p.id }) { _, preset ->
                val isSelected = preset.id == selectedPreset?.id
                val isDefault = preset.id == state.activePresetId
                val hasPrefill = preset.blocks
                    .lastOrNull { it.enabled && it.type != PromptBlockType.CachePoint }
                    ?.let { it.type.supportsRole && it.roleEnum == PromptBlockRole.Bot } == true
                val shape = RoundedCornerShape(16.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(shape)
                        .background(NamiColors.Card)
                        .border(if (isSelected) 2.dp else 1.dp, if (isSelected) NamiColors.Ink else NamiColors.Line, shape)
                        .clickable { selectedId = preset.id }
                        .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = preset.name,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = NamiColors.Ink,
                        )
                        Text(
                            text = buildString {
                                append("블록 ${preset.blocks.size}개")
                                if (hasPrefill) append(" · 봇 프리필 켜짐")
                                if (isDefault) append(" · 기본 프리셋 (★)")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = NamiColors.Sub,
                        )
                    }
                    IconButton(onClick = { scope.launch { repository.setActivePreset(preset.id) } }) {
                        Icon(
                            imageVector = if (isDefault) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            contentDescription = "기본 프리셋 지정",
                            tint = if (isDefault) NamiColors.Accent else NamiColors.Sub,
                        )
                    }
                }
            }

            item(key = "sec_actions") {
                Spacer(Modifier.height(10.dp))
                CardPanel {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            enabled = selectedPreset != null,
                            onClick = { selectedPreset?.let { onOpenBlocks(it.id) } },
                            colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                        ) {
                            Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("블록 편집")
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    selectedId = repository.addPreset("프리셋 ${state.presets.size + 1}")
                                }
                            },
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("새 프리셋", color = NamiColors.Ink)
                        }
                        if (selectedPreset != null) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        repository.duplicatePreset(selectedPreset.id)?.let { selectedId = it }
                                    }
                                },
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("복제", color = NamiColors.Ink)
                            }
                            OutlinedButton(
                                onClick = {
                                    renameInput = selectedPreset.name
                                    renameDialog = true
                                },
                            ) {
                                Text("이름 변경", color = NamiColors.Ink)
                            }
                            if (state.presets.size > 1) {
                                OutlinedButton(onClick = { confirmDelete = true }) {
                                    Icon(Icons.Outlined.Delete, contentDescription = null, tint = NamiColors.Danger, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("삭제", color = NamiColors.Danger)
                                }
                            }
                        }
                    }
                }
            }

            if (PlatformBridge.pickJsonFileToRead != null || PlatformBridge.pickJsonFileToSave != null) {
                item(key = "sec_io") { SectionHeader("JSON 내보내기 · 가져오기") }
                item(key = "io_card") {
                    CardPanel {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (selectedPreset != null && PlatformBridge.pickJsonFileToSave != null) {
                                OutlinedButton(
                                    onClick = {
                                        val safeName = selectedPreset.name.replace(Regex("[^\\w가-힣-]+"), "_")
                                        PlatformBridge.pickJsonFileToSave?.invoke("선택한 프리셋 내보내기", "sgu-preset-$safeName.json") { file ->
                                            if (file == null) return@invoke
                                            scope.launch {
                                                val json = repository.exportPresetsJson(listOf(selectedPreset))
                                                AtomicFileStore.writeTextAtomic(file, json)
                                                statusMsg = "'${selectedPreset.name}' 프리셋을 저장했어요."
                                            }
                                        }
                                    },
                                ) {
                                    Icon(Icons.Outlined.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("선택 프리셋 내보내기", color = NamiColors.Ink)
                                }
                            }
                            if (PlatformBridge.pickJsonFileToSave != null) {
                                OutlinedButton(
                                    onClick = {
                                        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                                        PlatformBridge.pickJsonFileToSave?.invoke("전체 프리셋 내보내기", "sgu-presets-$date.json") { file ->
                                            if (file == null) return@invoke
                                            scope.launch {
                                                val json = repository.exportPresetsJson(state.presets)
                                                AtomicFileStore.writeTextAtomic(file, json)
                                                statusMsg = "프리셋 ${state.presets.size}개를 내보냈어요."
                                            }
                                        }
                                    },
                                ) {
                                    Text("전체 내보내기", color = NamiColors.Ink)
                                }
                            }
                            if (PlatformBridge.pickJsonFileToRead != null) {
                                OutlinedButton(
                                    onClick = {
                                        PlatformBridge.pickJsonFileToRead?.invoke("SGU 프롬프트 프리셋 JSON 선택") { raw ->
                                            if (raw.isNullOrBlank()) return@invoke
                                            scope.launch {
                                                runCatching { repository.importPresetsJson(raw) }
                                                    .onSuccess { added ->
                                                        added.lastOrNull()?.let { selectedId = it }
                                                        statusMsg = "프리셋 ${added.size}개를 가져왔어요."
                                                    }
                                                    .onFailure { t ->
                                                        statusMsg = "가져오기 실패: ${t.message}"
                                                    }
                                            }
                                        }
                                    },
                                ) {
                                    Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("JSON 가져오기", color = NamiColors.Ink)
                                }
                            }
                        }
                        if (!statusMsg.isNullOrBlank()) {
                            Text(statusMsg.orEmpty(), style = MaterialTheme.typography.bodySmall, color = NamiColors.Sub)
                        }
                    }
                }
            }
        }
    }

    if (renameDialog && selectedPreset != null) {
        AlertDialog(
            onDismissRequest = { renameDialog = false },
            containerColor = NamiColors.Card,
            title = { Text("프리셋 이름 변경") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    singleLine = true,
                    colors = presetFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameInput.isNotBlank(),
                    onClick = {
                        val id = selectedPreset.id
                        val nextName = renameInput.trim()
                        renameDialog = false
                        scope.launch { repository.renamePreset(id, nextName) }
                    },
                ) { Text("저장", color = NamiColors.Ink) }
            },
            dismissButton = {
                TextButton(onClick = { renameDialog = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }

    if (confirmDelete && selectedPreset != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = NamiColors.Card,
            title = { Text("프리셋 삭제") },
            text = { Text("'${selectedPreset.name}' 프리셋을 삭제할까요?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = selectedPreset.id
                        confirmDelete = false
                        scope.launch {
                            repository.deletePreset(id)
                            selectedId = repository.state.value.activePresetId
                        }
                    },
                ) { Text("삭제", color = NamiColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PromptPresetBlocksScreen(
    presetId: String,
    repository: PromptPresetRepository,
    builtinPromptsRepository: BuiltinPromptsRepository,
    onBack: () -> Unit,
) {
    val state by repository.state.collectAsState()
    val builtinState by builtinPromptsRepository.state.collectAsState()
    val preset = state.presets.firstOrNull { it.id == presetId }
    val scope = rememberCoroutineScope()

    var editingBlockIndex by remember { mutableStateOf<Int?>(null) }
    var showAddBlockDialog by remember { mutableStateOf(false) }
    var showRestoreConfirm by remember { mutableStateOf(false) }

    if (preset == null) {
        BackHandler(onBack = onBack)
        Scaffold(
            containerColor = NamiColors.Bg,
            topBar = { NamiTopBar(title = "블록 편집", onBack = onBack) },
        ) { pad ->
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
                Text("프리셋을 찾을 수 없어요.", color = NamiColors.Sub)
            }
        }
        return
    }

    val blocks = preset.blocks

    editingBlockIndex?.let { idx ->
        val block = blocks.getOrNull(idx)
        if (block != null) {
            PromptBlockDetailEditor(
                block = block,
                defaultOutputFormat = builtinState.get("main.outputFormat"),
                onSave = { updated ->
                    scope.launch {
                        val next = blocks.toMutableList().apply { this[idx] = updated }
                        repository.replaceBlocks(preset.id, next)
                    }
                    editingBlockIndex = null
                },
                onDelete = {
                    scope.launch {
                        val next = blocks.filterIndexed { i, _ -> i != idx }
                        repository.replaceBlocks(preset.id, next)
                    }
                    editingBlockIndex = null
                },
                onBack = { editingBlockIndex = null },
            )
            return
        } else {
            editingBlockIndex = null
        }
    }

    BackHandler(onBack = onBack)

    val prefillIndex = blocks.indexOfLast { it.enabled && it.type != PromptBlockType.CachePoint }
        .let { lastIdx ->
            if (lastIdx >= 0 &&
                blocks[lastIdx].type.supportsRole &&
                blocks[lastIdx].roleEnum == PromptBlockRole.Bot &&
                (blocks[lastIdx].type != PromptBlockType.Text || blocks[lastIdx].text.isNotBlank())
            ) {
                lastIdx
            } else {
                -1
            }
        }

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = "블록 편집",
                subtitle = preset.name,
                onBack = onBack,
            )
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = pad.calculateTopPadding()),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            item(key = "hint") {
                Text(
                    text = "위에서 아래 순서대로 메인 프로세서 프롬프트가 조립됩니다. 각 블록의 역할은 시스템 · 유저 · 봇 3가지로 나뉘며, 켜져 있는 맨 마지막 블록이 '봇' 역할이면 모델이 그 문장에 이어서 답하는 프리필로 동작합니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NamiColors.Sub,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }

            itemsIndexed(blocks, key = { _, b -> b.id }) { idx, b ->
                val shape = RoundedCornerShape(16.dp)
                val isPrefill = idx == prefillIndex
                val meta = when (b.type) {
                    PromptBlockType.Chat -> "${b.type.label} · ${b.chatRangeSummary()}"
                    PromptBlockType.CachePoint -> "${b.type.label} · 깊이 ${b.cacheDepth} · 대상 ${b.cacheRoleLabel()}"
                    else -> b.type.label
                } + (if (!b.enabled) " · 꺼짐" else "")

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 3.dp)
                        .clip(shape)
                        .background(NamiColors.Card)
                        .border(1.dp, if (isPrefill) NamiColors.Accent else NamiColors.Line, shape)
                        .clickable { editingBlockIndex = idx }
                        .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(vertical = 4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            BlockRoleBadge(block = b, isPrefill = isPrefill)
                            Text(
                                text = b.name.ifBlank { b.type.label },
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = if (b.enabled) NamiColors.Ink else NamiColors.Sub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = NamiColors.Sub,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    NamiSwitch(checked = b.enabled) { on ->
                        scope.launch {
                            val next = blocks.toMutableList().apply { this[idx] = b.copy(enabled = on) }
                            repository.replaceBlocks(preset.id, next)
                        }
                    }
                    IconButton(
                        enabled = idx > 0,
                        onClick = {
                            scope.launch {
                                val next = blocks.toMutableList().apply {
                                    val tmp = this[idx]
                                    this[idx] = this[idx - 1]
                                    this[idx - 1] = tmp
                                }
                                repository.replaceBlocks(preset.id, next)
                            }
                        },
                    ) {
                        Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "위로", tint = NamiColors.Sub)
                    }
                    IconButton(
                        enabled = idx < blocks.lastIndex,
                        onClick = {
                            scope.launch {
                                val next = blocks.toMutableList().apply {
                                    val tmp = this[idx]
                                    this[idx] = this[idx + 1]
                                    this[idx + 1] = tmp
                                }
                                repository.replaceBlocks(preset.id, next)
                            }
                        },
                    ) {
                        Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "아래로", tint = NamiColors.Sub)
                    }
                }
            }

            item(key = "bottom_btns") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { showAddBlockDialog = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("블록 추가", color = NamiColors.Ink)
                    }
                    OutlinedButton(
                        onClick = { showRestoreConfirm = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("기본값 복원", color = NamiColors.Ink)
                    }
                }
            }
        }
    }

    if (showAddBlockDialog) {
        AlertDialog(
            onDismissRequest = { showAddBlockDialog = false },
            containerColor = NamiColors.Card,
            title = { Text("블록 추가") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(NamiColors.AccentSoft)
                            .clickable {
                                showAddBlockDialog = false
                                scope.launch {
                                    val next = blocks + PromptPresetRepository.newBlockOf(
                                        type = PromptBlockType.Text,
                                        roleOverride = PromptBlockRole.Bot,
                                        nameOverride = "프리필",
                                    )
                                    repository.replaceBlocks(preset.id, next)
                                    editingBlockIndex = next.lastIndex
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text("프리필 (봇 역할 텍스트)", style = MaterialTheme.typography.labelLarge, color = NamiColors.Accent)
                        Text("맨 끝에 두면 모델이 이 문장에 바로 이어서 답변을 시작합니다.", style = MaterialTheme.typography.bodySmall, color = NamiColors.Ink)
                    }

                    PromptBlockType.entries.forEach { t ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(NamiColors.SurfaceMuted)
                                .clickable {
                                    showAddBlockDialog = false
                                    scope.launch {
                                        val next = blocks + PromptPresetRepository.newBlockOf(t)
                                        repository.replaceBlocks(preset.id, next)
                                        editingBlockIndex = next.lastIndex
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text(t.label, style = MaterialTheme.typography.labelLarge, color = NamiColors.Ink)
                            Text(t.description, style = MaterialTheme.typography.bodySmall, color = NamiColors.Sub)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAddBlockDialog = false }) { Text("닫기", color = NamiColors.Sub) }
            },
        )
    }

    if (showRestoreConfirm) {
        AlertDialog(
            onDismissRequest = { showRestoreConfirm = false },
            containerColor = NamiColors.Card,
            title = { Text("기본 블록 복원") },
            text = { Text("'${preset.name}'의 블록 구성을 SGU 기본 10단 블록으로 되돌릴까요?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRestoreConfirm = false
                        scope.launch { repository.resetBlocksToDefault(preset.id) }
                    },
                ) { Text("복원", color = NamiColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreConfirm = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }
}

@Composable
private fun BlockRoleBadge(block: PromptBlock, isPrefill: Boolean) {
    val (label, bg, fg) = when (block.type) {
        PromptBlockType.Chat -> Triple("챗", NamiColors.SurfaceMuted, NamiColors.Sub)
        PromptBlockType.CachePoint -> Triple("캐시", NamiColors.SurfaceMuted, NamiColors.Sub)
        else -> when (block.roleEnum) {
            PromptBlockRole.System -> Triple("시스템", NamiColors.Pill, NamiColors.Ink)
            PromptBlockRole.User -> Triple("유저", Color(0xFFE5EFFA), Color(0xFF1F4E79))
            PromptBlockRole.Bot -> Triple(
                if (isPrefill) "봇 · 프리필" else "봇",
                NamiColors.AccentSoft,
                NamiColors.Accent,
            )
        }
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = fg,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun PromptBlockDetailEditor(
    block: PromptBlock,
    defaultOutputFormat: String,
    onSave: (PromptBlock) -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
) {
    var name by remember(block) { mutableStateOf(block.name) }
    var roleEnum by remember(block) { mutableStateOf(block.roleEnum) }
    var text by remember(block) { mutableStateOf(block.text) }
    var fieldFormat by remember(block) { mutableStateOf(block.fieldFormat) }
    var rangeStartInput by remember(block) { mutableStateOf(block.rangeStart.toString()) }
    var rangeEndInput by remember(block) { mutableStateOf(block.rangeEnd) }
    var cacheDepthInput by remember(block) { mutableStateOf(block.cacheDepth.toString()) }
    var cacheRole by remember(block) { mutableStateOf(block.cacheRole) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun buildUpdated(): PromptBlock = block.copy(
        name = name.trim().ifEmpty { block.type.label },
        role = roleEnum.wireValue,
        text = text,
        fieldFormat = fieldFormat.ifBlank { PromptBlock.DEFAULT_FIELD_FORMAT },
        rangeStart = rangeStartInput.trim().toIntOrNull() ?: block.rangeStart,
        rangeEnd = rangeEndInput.trim().ifEmpty { "end" },
        cacheDepth = (cacheDepthInput.trim().toIntOrNull() ?: block.cacheDepth).coerceAtLeast(1),
        cacheRole = cacheRole,
    )

    BackHandler { onSave(buildUpdated()) }

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = block.type.label,
                subtitle = block.type.description,
                onBack = { onSave(buildUpdated()) },
                actions = {
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Outlined.Delete, contentDescription = "블록 삭제", tint = NamiColors.Danger)
                    }
                    IconButton(onClick = { onSave(buildUpdated()) }) {
                        Icon(Icons.Outlined.Check, contentDescription = "저장", tint = NamiColors.Accent)
                    }
                },
            )
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = pad.calculateTopPadding()),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            item(key = "sec_base") { SectionHeader("블록 설정 · 역할") }
            item(key = "base_card") {
                CardPanel {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("블록 이름") },
                        singleLine = true,
                        colors = presetFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (block.type.supportsRole) {
                        Text("역할 구분", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(
                                PromptBlockRole.System to "시스템",
                                PromptBlockRole.User to "유저",
                                PromptBlockRole.Bot to "봇 (프리필)",
                            ).forEach { (r, lbl) ->
                                SelectChip(label = lbl, selected = roleEnum == r, onClick = { roleEnum = r })
                            }
                        }
                        Text(
                            text = roleEnum.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (roleEnum == PromptBlockRole.Bot) NamiColors.Accent else NamiColors.Sub,
                        )
                    }
                    if (block.type == PromptBlockType.Chat) {
                        Text("챗 범위 (-1000 ~ end = 전체, 음수는 뒤에서부터)", style = MaterialTheme.typography.bodySmall, color = NamiColors.Sub)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = rangeStartInput,
                                onValueChange = { rangeStartInput = it },
                                label = { Text("시작 (rangeStart)") },
                                singleLine = true,
                                colors = presetFieldColors(),
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = rangeEndInput,
                                onValueChange = { rangeEndInput = it },
                                label = { Text("끝 (숫자 또는 end)") },
                                singleLine = true,
                                colors = presetFieldColors(),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (block.type == PromptBlockType.CachePoint) {
                        OutlinedTextField(
                            value = cacheDepthInput,
                            onValueChange = { cacheDepthInput = it },
                            label = { Text("깊이 (depth)") },
                            singleLine = true,
                            colors = presetFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text("대상 역할", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                "all" to "전체",
                                "system" to "시스템",
                                "user" to "유저",
                                "assistant" to "봇",
                            ).forEach { (cr, lbl) ->
                                SelectChip(label = lbl, selected = cacheRole == cr, onClick = { cacheRole = cr })
                            }
                        }
                    }
                    if (block.type == PromptBlockType.FieldData) {
                        OutlinedTextField(
                            value = fieldFormat,
                            onValueChange = { fieldFormat = it },
                            label = { Text("필드 포맷 ({{label}}, {{id}}, {{value}})") },
                            minLines = 2,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            colors = presetFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            if (block.type !in setOf(PromptBlockType.Chat, PromptBlockType.CachePoint)) {
                item(key = "sec_text") {
                    SectionHeader(
                        when (block.type) {
                            PromptBlockType.OutputFormat -> "커스텀 출력 형식 (비워 두면 내장 프롬프트 출력 형식 사용)"
                            PromptBlockType.FieldData, PromptBlockType.FieldSchema, PromptBlockType.References -> "감싸는 글 ({{slot}} 위치에 내용 삽입)"
                            else -> if (roleEnum == PromptBlockRole.Bot) "봇 프리필 본문" else "프롬프트 본문"
                        },
                    )
                }
                item(key = "text_card") {
                    CardPanel {
                        if (block.type == PromptBlockType.OutputFormat && text.isBlank()) {
                            Text(
                                text = "내장 프롬프트 기본 출력 형식 미리보기:\n\n$defaultOutputFormat",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = NamiColors.Sub,
                            )
                        }
                        OutlinedTextField(
                            value = text,
                            onValueChange = { text = it },
                            minLines = 8,
                            placeholder = {
                                if (roleEnum == PromptBlockRole.Bot && block.type == PromptBlockType.Text) {
                                    Text("예: {\"message\": \"")
                                }
                            },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            colors = presetFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = NamiColors.Card,
            title = { Text("블록 삭제") },
            text = { Text("'${block.name}' 블록을 프리셋에서 삭제할까요?") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("삭제", color = NamiColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("취소", color = NamiColors.Sub) }
            },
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
