package space.sgu.next.ui.workshop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import space.sgu.next.data.api.ApiRepository
import space.sgu.next.data.preset.PromptPresetRepository
import space.sgu.next.data.reference.ReferenceActivation
import space.sgu.next.data.reference.ReferenceKind
import space.sgu.next.data.reference.ReferenceRepository
import space.sgu.next.data.workshop.WorkshopFields
import space.sgu.next.data.workshop.WorkshopRepository
import space.sgu.next.data.workshop.WorkshopTurn
import space.sgu.next.ui.settings.NamiSwitch
import space.sgu.next.ui.theme.NamiColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkshopTab(
    characterId: String,
    workshopRepository: WorkshopRepository,
    apiRepository: ApiRepository,
    promptPresetRepository: PromptPresetRepository,
    referenceRepository: ReferenceRepository,
) {
    val session by workshopRepository.sessionFor(characterId).collectAsState()
    val live by workshopRepository.liveFor(characterId).collectAsState()
    val api by apiRepository.state.collectAsState()
    val presetState by promptPresetRepository.state.collectAsState()
    val refState by referenceRepository.state.collectAsState()
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var input by rememberSaveable(characterId) { mutableStateOf("") }
    var showPresetPicker by remember { mutableStateOf(false) }
    var showPermissions by remember { mutableStateOf(false) }
    var previewText by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    LaunchedEffect(characterId) {
        workshopRepository.load(characterId)
    }

    LaunchedEffect(session.turns.size, live.running, live.streamingMessage.length) {
        val count = session.turns.size + if (live.running) 1 else 0
        if (count > 0) {
            listState.animateScrollToItem(count - 1)
        }
    }

    val mainModel = api.model(api.processors.mainModelId)
    val mainProvider = mainModel?.let { api.provider(it.providerId) }
    val activePreset = session.presetId?.let { id -> presetState.presets.firstOrNull { it.id == id } }
        ?: presetState.activePreset

    fun submit() {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || live.running) return
        input = ""
        workshopRepository.sendCommand(characterId, trimmed)
    }

    Column(modifier = Modifier.fillMaxSize().background(NamiColors.Bg)) {
        // Top status / quick-action bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusChip(
                text = mainModel?.let { "${it.name}${if (mainProvider?.stream == false) " · 일괄" else ""}" } ?: "모델 미지정",
                accent = mainModel != null,
                onClick = null,
            )
            StatusChip(
                text = "프리셋: ${activePreset?.name ?: "기본"}",
                onClick = { showPresetPicker = true },
            )
            StatusChip(
                text = "권한 · 참고 (${session.viewFields.size}/${session.editFields.size})",
                icon = Icons.Outlined.Tune,
                onClick = { showPermissions = true },
            )
            StatusChip(
                text = "프롬프트 미리보기",
                icon = Icons.Outlined.Visibility,
                onClick = {
                    scope.launch {
                        val p = workshopRepository.previewPrompt(characterId, input)
                        previewText = "예상 약 ${p.estimatedTokens} 토큰${if (p.prefill != null) " · 봇 프리필 포함" else ""}\n\n${p.previewText()}"
                    }
                },
            )
            if (session.turns.isNotEmpty() && !live.running) {
                StatusChip(
                    text = "대화 비우기",
                    icon = Icons.Outlined.DeleteOutline,
                    onClick = { confirmClear = true },
                )
            }
        }
        HorizontalDivider(color = NamiColors.Line)

        // Chat transcript
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (session.turns.isEmpty() && !live.running) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = NamiColors.Sub,
                        modifier = Modifier.size(32.dp),
                    )
                    Text(
                        text = "작업실 AI 대화",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = NamiColors.Ink,
                    )
                    Text(
                        text = if (mainModel == null) {
                            "먼저 설정 › 프로세서 배정에서 Vertex AI 메인 모델을 지정해 주세요."
                        } else {
                            "캐릭터 디스크립션, 첫 메시지, 로어북, 이미지 태그 등을 자연어로 지시하면 메인 프로세서가 바로 반영합니다."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = NamiColors.Sub,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(session.turns, key = { it.id }) { turn ->
                        WorkshopTurnView(
                            turn = turn,
                            onUndo = {
                                scope.launch { workshopRepository.undoTurn(characterId, turn.id) }
                            },
                        )
                    }
                    if (live.running) {
                        item(key = "live_turn") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                UserBubble(live.activeCommand)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(NamiColors.Card)
                                        .border(1.dp, NamiColors.Accent, RoundedCornerShape(16.dp))
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = NamiColors.Accent,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = live.phase.ifBlank { "응답 생성 중…" },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = NamiColors.Accent,
                                        )
                                    }
                                    if (live.streamingMessage.isNotBlank()) {
                                        Text(
                                            text = live.streamingMessage,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = NamiColors.Ink,
                                        )
                                    }
                                    if (live.streamingReasoning.isNotBlank()) {
                                        Text(
                                            text = "사고 과정: ${live.streamingReasoning.takeLast(180)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = NamiColors.Sub,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Composer bar
        HorizontalDivider(color = NamiColors.Line)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(NamiColors.Card)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("지시나 대화를 입력하세요 (Ctrl+Enter 전송)") },
                minLines = 1,
                maxLines = 5,
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = NamiColors.Bg,
                    focusedContainerColor = NamiColors.Bg,
                    unfocusedBorderColor = NamiColors.Line,
                    focusedBorderColor = NamiColors.Ink,
                ),
                modifier = Modifier
                    .weight(1f)
                    .onPreviewKeyEvent { e ->
                        if (e.type == KeyEventType.KeyDown && e.isCtrlPressed && e.key == Key.Enter) {
                            submit()
                            true
                        } else {
                            false
                        }
                    },
            )
            if (live.running) {
                IconButton(
                    onClick = { workshopRepository.cancel(characterId) },
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(NamiColors.Danger),
                ) {
                    Icon(Icons.Outlined.Stop, contentDescription = "중지", tint = Color.White)
                }
            } else {
                val canSend = input.isNotBlank() && mainModel != null
                IconButton(
                    enabled = canSend,
                    onClick = ::submit,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (canSend) NamiColors.Ink else NamiColors.SurfaceMuted),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Send,
                        contentDescription = "전송",
                        tint = if (canSend) Color.White else NamiColors.Sub,
                    )
                }
            }
        }
    }

    // ---- Preset Picker Dialog ----
    if (showPresetPicker) {
        AlertDialog(
            onDismissRequest = { showPresetPicker = false },
            containerColor = NamiColors.Card,
            title = { Text("작업실 프롬프트 프리셋 선택") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = {
                            showPresetPicker = false
                            scope.launch { workshopRepository.setPresetId(characterId, null) }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "기본 활성 프리셋 따라가기 (${presetState.activePreset?.name ?: "기본"})" +
                                if (session.presetId == null) " ✓" else "",
                            color = NamiColors.Ink,
                        )
                    }
                    presetState.presets.forEach { p ->
                        TextButton(
                            onClick = {
                                showPresetPicker = false
                                scope.launch { workshopRepository.setPresetId(characterId, p.id) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "${p.name} (블록 ${p.blocks.size}개)" +
                                    if (session.presetId == p.id) " ✓" else "",
                                color = NamiColors.Ink,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPresetPicker = false }) { Text("닫기", color = NamiColors.Sub) }
            },
        )
    }

    // ---- Field Permissions & References Dialog ----
    if (showPermissions) {
        val groupedFields = remember { WorkshopFields.all.groupBy { it.group } }
        val textRefs = remember(refState.items) {
            refState.items.filter { it.kind == ReferenceKind.Text || it.kind == ReferenceKind.Persona }
        }
        AlertDialog(
            onDismissRequest = { showPermissions = false },
            containerColor = NamiColors.Card,
            title = { Text("열람 · 편집 권한 및 참고자료") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    groupedFields.forEach { (group, list) ->
                        Text(group, style = MaterialTheme.typography.labelLarge, color = NamiColors.Accent)
                        list.forEach { spec ->
                            val canView = spec.id in session.viewFields
                            val canEdit = spec.id in session.editFields
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = spec.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NamiColors.Ink,
                                    modifier = Modifier.weight(1f),
                                )
                                StatusChip(
                                    text = "열람",
                                    accent = canView,
                                    onClick = { scope.launch { workshopRepository.toggleViewField(characterId, spec.id) } },
                                )
                                StatusChip(
                                    text = "편집",
                                    accent = canEdit,
                                    onClick = { scope.launch { workshopRepository.toggleEditField(characterId, spec.id) } },
                                )
                            }
                        }
                    }
                    if (textRefs.isNotEmpty()) {
                        HorizontalDivider(color = NamiColors.Line)
                        Text("참고자료 (이 캐릭터에 포함)", style = MaterialTheme.typography.labelLarge, color = NamiColors.Accent)
                        textRefs.forEach { ref ->
                            val alwaysOn = ref.activation == ReferenceActivation.Always
                            val checked = alwaysOn || ref.id in session.enabledRefIds
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(ref.name, style = MaterialTheme.typography.bodySmall, color = NamiColors.Ink)
                                    if (alwaysOn) {
                                        Text("전역 항상 켜짐", style = MaterialTheme.typography.labelSmall, color = NamiColors.Sub)
                                    }
                                }
                                NamiSwitch(checked = checked) {
                                    if (!alwaysOn) {
                                        scope.launch { workshopRepository.toggleReference(characterId, ref.id) }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPermissions = false }) { Text("닫기", color = NamiColors.Ink) }
            },
        )
    }

    // ---- Prompt Preview Dialog ----
    previewText?.let { text ->
        AlertDialog(
            onDismissRequest = { previewText = null },
            containerColor = NamiColors.Card,
            title = { Text("조립된 프롬프트 미리보기") },
            text = {
                Box(
                    modifier = Modifier
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = NamiColors.Ink,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { previewText = null }) { Text("닫기", color = NamiColors.Ink) }
            },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = NamiColors.Card,
            title = { Text("작업실 대화 비우기") },
            text = { Text("이 캐릭터의 작업실 대화 기록을 모두 비울까요? 이미 저장된 캐릭터 카드 내용은 그대로 유지됩니다.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        scope.launch { workshopRepository.clearTurns(characterId) }
                    },
                ) { Text("비우기", color = NamiColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkshopTurnView(
    turn: WorkshopTurn,
    onUndo: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        UserBubble(turn.command)

        val isError = turn.status == "error"
        val shape = RoundedCornerShape(16.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(NamiColors.Card)
                .border(1.dp, if (isError) NamiColors.Danger else NamiColors.Line, shape)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isError) {
                Text(
                    text = turn.error ?: "요청 처리 중 오류가 발생했어요.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NamiColors.Danger,
                )
            } else {
                Text(
                    text = turn.response.ifBlank { "(응답 없음)" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = NamiColors.Ink,
                )
            }

            if (turn.edits.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    turn.edits.forEach { e ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (e.rejected) NamiColors.SurfaceMuted else NamiColors.AccentSoft)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = (if (e.rejected) "되돌림 · " else "반영 · ") + e.summary,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (e.rejected) NamiColors.Sub else NamiColors.Accent,
                            )
                        }
                    }
                }
            }

            val canUndo = turn.edits.any { !it.rejected && it.beforeCardSnapshot != null }
            val metaParts = buildList {
                if (turn.modelName.isNotBlank()) add(turn.modelName)
                if (turn.inputTokens != null || turn.outputTokens != null) {
                    add("토큰 ${turn.inputTokens ?: "-"} / ${turn.outputTokens ?: "-"}")
                }
                if (turn.elapsedMs > 0L) {
                    add("%.1fs".format(turn.elapsedMs / 1000.0))
                }
            }
            if (metaParts.isNotEmpty() || canUndo) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = metaParts.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = NamiColors.Sub,
                        modifier = Modifier.weight(1f),
                    )
                    if (canUndo) {
                        TextButton(onClick = onUndo, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                            Icon(Icons.Outlined.Undo, contentDescription = null, modifier = Modifier.size(14.dp), tint = NamiColors.Sub)
                            Spacer(Modifier.width(4.dp))
                            Text("되돌리기", style = MaterialTheme.typography.labelSmall, color = NamiColors.Sub)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Box(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(NamiColors.Ink)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(text = text, style = MaterialTheme.typography.bodyMedium, color = Color.White)
        }
    }
}

@Composable
private fun StatusChip(
    text: String,
    accent: Boolean = false,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: (() -> Unit)?,
) {
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (accent) NamiColors.AccentSoft else NamiColors.SurfaceMuted)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (accent) NamiColors.Accent else NamiColors.Ink,
                modifier = Modifier.size(14.dp),
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = if (accent) NamiColors.Accent else NamiColors.Ink,
            maxLines = 1,
        )
    }
}
