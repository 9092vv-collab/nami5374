package space.sgu.next.ui.workshop

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import space.sgu.next.core.platform.PlatformBridge
import space.sgu.next.data.api.ApiRepository
import space.sgu.next.data.character.CardFields
import space.sgu.next.data.preset.PromptPresetRepository
import space.sgu.next.data.reference.ReferenceActivation
import space.sgu.next.data.reference.ReferenceKind
import space.sgu.next.data.reference.ReferenceRepository
import space.sgu.next.data.workshop.AttachedImage
import space.sgu.next.data.workshop.WorkshopFields
import space.sgu.next.data.workshop.WorkshopRepository
import space.sgu.next.data.workshop.WorkshopTurn
import space.sgu.next.ui.settings.NamiSwitch
import space.sgu.next.ui.theme.NamiColors

// Antigravity-inspired clean neutral & Google-blue accents
private val AgSurface = Color(0xFFF8F9FB)
private val AgCard = Color(0xFFFFFFFF)
private val AgUserBubble = Color(0xFFEEF2F8)
private val AgUserBorder = Color(0xFFDDE4F0)
private val AgBlue = Color(0xFF1A73E8)
private val AgBlueSoft = Color(0xFFE8F0FE)
private val AgBorder = Color(0xFFE3E7EE)
private val AgSubText = Color(0xFF5F6368)
private val AgInk = Color(0xFF1F1F1F)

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
    val inputFocus = remember { FocusRequester() }

    var input by rememberSaveable(characterId) { mutableStateOf("") }
    var editingTurnId by rememberSaveable(characterId) { mutableStateOf<String?>(null) }
    val attachedImages = remember(characterId) { mutableStateListOf<AttachedImage>() }

    var showPresetPicker by remember { mutableStateOf(false) }
    var showPermissions by remember { mutableStateOf(false) }
    var previewText by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var deletingTurn by remember { mutableStateOf<WorkshopTurn?>(null) }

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

    fun tryPasteClipboardImage(): Boolean {
        val clip = PlatformBridge.readClipboardImage?.invoke() ?: return false
        attachedImages.add(
            AttachedImage(
                id = CardFields.shortId("img"),
                mimeType = clip.first,
                bytes = clip.second,
                label = "클립보드 캡처 ${attachedImages.size + 1}",
            ),
        )
        return true
    }

    fun pickImageFile() {
        PlatformBridge.pickFileToOpen?.invoke("첨부할 이미지 선택", "*.png;*.jpg;*.jpeg;*.webp") { file ->
            if (file == null || !file.exists()) return@invoke
            runCatching {
                val bytes = file.readBytes()
                val ext = file.extension.lowercase()
                val mime = when (ext) {
                    "jpg", "jpeg" -> "image/jpeg"
                    "webp" -> "image/webp"
                    else -> "image/png"
                }
                attachedImages.add(
                    AttachedImage(
                        id = CardFields.shortId("img"),
                        mimeType = mime,
                        bytes = bytes,
                        label = file.name,
                    ),
                )
            }
        }
    }

    fun submit() {
        if (live.running) return
        val trimmed = input.trim()
        val imgs = attachedImages.toList()
        if (trimmed.isEmpty() && imgs.isEmpty()) return

        val editId = editingTurnId
        input = ""
        editingTurnId = null
        attachedImages.clear()

        if (editId != null) {
            workshopRepository.rerollTurn(
                characterId = characterId,
                turnId = editId,
                overrideCommand = trimmed,
                images = imgs,
            )
        } else {
            workshopRepository.sendCommand(
                characterId = characterId,
                rawCommand = trimmed,
                images = imgs,
            )
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(AgSurface)) {
        // Minimal Antigravity top utility strip
        Box(
            modifier = Modifier.fillMaxWidth().background(AgCard),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier
                    .widthIn(max = 880.dp)
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AgHeaderPill(
                    text = mainModel?.let {
                        "${it.name}${if (mainProvider?.stream == false) " · 일괄" else ""}"
                    } ?: "모델 미지정",
                    dotColor = if (mainModel != null) Color(0xFF1E8E3E) else AgSubText,
                    highlighted = mainModel != null,
                    onClick = null,
                )
                AgHeaderPill(
                    text = activePreset?.name ?: "기본 프리셋",
                    onClick = { showPresetPicker = true },
                )
                AgHeaderPill(
                    text = "권한 ${session.viewFields.size}/${session.editFields.size}",
                    icon = Icons.Outlined.Tune,
                    onClick = { showPermissions = true },
                )
                AgHeaderPill(
                    text = if (session.webSearch) "웹검색 ON" else "웹검색",
                    icon = Icons.Outlined.Public,
                    highlighted = session.webSearch,
                    onClick = { scope.launch { workshopRepository.toggleWebSearch(characterId) } },
                )
                AgHeaderPill(
                    text = "프롬프트",
                    icon = Icons.Outlined.Visibility,
                    onClick = {
                        scope.launch {
                            val p = workshopRepository.previewPrompt(characterId, input, attachedImages.toList())
                            previewText = "예상 약 ${p.estimatedTokens} 토큰${if (p.prefill != null) " · 봇 프리필 포함" else ""}\n\n${p.previewText()}"
                        }
                    },
                )
                val sessionCostUsd = remember(session.turns) { session.turns.sumOf { it.costUsd ?: 0.0 } }
                val sessionInTok = remember(session.turns) { session.turns.sumOf { (it.inputTokens ?: 0).toLong() } }
                val sessionOutTok = remember(session.turns) { session.turns.sumOf { ((it.outputTokens ?: 0) + (it.thoughtTokens ?: 0)).toLong() } }
                AgHeaderPill(
                    text = "세션 ${space.sgu.next.data.workshop.VertexPricing.formatUsd(sessionCostUsd)}",
                    highlighted = sessionCostUsd > 0.0,
                    onClick = {
                        val inFmt = space.sgu.next.data.workshop.VertexPricing.formatTokens(sessionInTok)
                        val outFmt = space.sgu.next.data.workshop.VertexPricing.formatTokens(sessionOutTok)
                        val costFmt = space.sgu.next.data.workshop.VertexPricing.formatUsd(sessionCostUsd)
                        previewText = "현재 세션 사용량 (${session.turns.size}턴)\n• 입력 토큰: $inFmt\n• 출력(+사고) 토큰: $outFmt\n• 예상 금액: $costFmt"
                    },
                )
                if (session.turns.isNotEmpty() && !live.running) {
                    AgHeaderPill(
                        text = "대화 비우기",
                        icon = Icons.Outlined.DeleteOutline,
                        onClick = { confirmClear = true },
                    )
                }
            }
        }
        HorizontalDivider(color = AgBorder)

        // Centered conversation stream
        Box(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (session.turns.isEmpty() && !live.running) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .widthIn(max = 520.dp)
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(AgBlueSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = AgBlue,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Text(
                        text = "무엇을 함께 만들어 볼까요?",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = AgInk,
                    )
                    Text(
                        text = if (mainModel == null) {
                            "설정 › 프로세서 배정에서 Vertex AI 메인 모델을 지정하면 바로 대화를 시작할 수 있어요."
                        } else {
                            "Enter로 전송, Shift+Enter로 줄바꿈, Ctrl+V로 캡처 이미지를 바로 붙여넣어 지시할 수 있습니다."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = AgSubText,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.widthIn(max = 880.dp).fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    items(session.turns, key = { it.id }) { turn ->
                        AntigravityTurnBlock(
                            turn = turn,
                            isBeingEdited = editingTurnId == turn.id,
                            busy = live.running,
                            onCopyUser = {
                                PlatformBridge.copyTextToClipboard?.invoke(turn.command)
                            },
                            onEditUser = {
                                editingTurnId = turn.id
                                input = turn.command
                                runCatching { inputFocus.requestFocus() }
                            },
                            onReroll = {
                                workshopRepository.rerollTurn(characterId, turn.id)
                            },
                            onDelete = {
                                deletingTurn = turn
                            },
                            onCopyReply = {
                                PlatformBridge.copyTextToClipboard?.invoke(turn.response)
                            },
                            onUndo = {
                                scope.launch { workshopRepository.undoTurn(characterId, turn.id) }
                            },
                        )
                    }

                    if (live.running) {
                        item(key = "live_turn") {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                UserMessageBubble(
                                    text = live.activeCommand,
                                    imageCount = live.activeImageCount,
                                    highlighted = false,
                                )
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(AgCard)
                                        .border(1.dp, AgBlue.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = AgBlue,
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = live.phase.ifBlank { "응답 생성 중…" },
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                                            color = AgBlue,
                                        )
                                    }
                                    if (live.streamingReasoning.isNotBlank()) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(AgSurface)
                                                .border(1.dp, AgBorder, RoundedCornerShape(12.dp))
                                                .padding(10.dp),
                                        ) {
                                            Text(
                                                text = "Thought · ${live.streamingReasoning.takeLast(240)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = AgSubText,
                                                maxLines = 4,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    if (live.streamingMessage.isNotBlank()) {
                                        Text(
                                            text = live.streamingMessage,
                                            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 23.sp),
                                            color = AgInk,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Antigravity Floating Composer Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 860.dp).fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = AgCard,
                shadowElevation = 2.dp,
                border = androidx.compose.foundation.BorderStroke(
                    width = if (editingTurnId != null) 1.5.dp else 1.dp,
                    color = if (editingTurnId != null) AgBlue else AgBorder,
                ),
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    // Active edit-mode banner
                    if (editingTurnId != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(AgBlueSoft)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Edit, contentDescription = null, tint = AgBlue, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "유저 입력 편집 중 · Enter로 수정 후 재전송",
                                style = MaterialTheme.typography.labelMedium,
                                color = AgBlue,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    val targetId = editingTurnId ?: return@TextButton
                                    val nextText = input.trim()
                                    editingTurnId = null
                                    input = ""
                                    if (nextText.isNotEmpty()) {
                                        scope.launch { workshopRepository.editTurnCommand(characterId, targetId, nextText) }
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            ) {
                                Text("텍스트만 저장", style = MaterialTheme.typography.labelMedium, color = AgBlue)
                            }
                            TextButton(
                                onClick = {
                                    editingTurnId = null
                                    input = ""
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            ) {
                                Text("취소", style = MaterialTheme.typography.labelMedium, color = AgSubText)
                            }
                        }
                    }

                    // Attached clipboard / file image thumbnails
                    if (attachedImages.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(bottom = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            attachedImages.forEach { img ->
                                val bmp = remember(img.id) {
                                    runCatching {
                                        BitmapFactory.decodeByteArray(img.bytes, 0, img.bytes.size)?.asImageBitmap()
                                    }.getOrNull()
                                }
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(AgSurface)
                                        .border(1.dp, AgBorder, RoundedCornerShape(12.dp)),
                                ) {
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp,
                                            contentDescription = img.label,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            Text("IMG", style = MaterialTheme.typography.labelSmall, color = AgSubText)
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(3.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xB3000000))
                                            .clickable { attachedImages.removeAll { it.id == img.id } },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Close,
                                            contentDescription = "제거",
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Borderless Antigravity input field (Enter sends, Shift+Enter newline, Ctrl+V pastes clipboard image)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 38.dp, max = 160.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                    ) {
                        if (input.isEmpty()) {
                            Text(
                                text = "메시지 입력… (Enter 전송 · Shift+Enter 줄바꿈 · Ctrl+V 이미지 캡처 붙여넣기)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AgSubText.copy(alpha = 0.75f),
                            )
                        }
                        BasicTextField(
                            value = input,
                            onValueChange = { input = it },
                            textStyle = TextStyle(
                                color = AgInk,
                                fontSize = 15.sp,
                                lineHeight = 22.sp,
                            ),
                            cursorBrush = SolidColor(AgBlue),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(inputFocus)
                                .onPreviewKeyEvent { e ->
                                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    // Ctrl+V / Cmd+V: if clipboard holds an image, attach it directly
                                    if ((e.isCtrlPressed || e.isMetaPressed) && e.key == Key.V) {
                                        if (tryPasteClipboardImage()) return@onPreviewKeyEvent true
                                    }
                                    // Enter sends; Shift+Enter inserts newline
                                    if ((e.key == Key.Enter || e.key == Key.NumPadEnter) && !e.isShiftPressed) {
                                        submit()
                                        return@onPreviewKeyEvent true
                                    }
                                    false
                                },
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    // Composer bottom toolbar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (PlatformBridge.pickFileToOpen != null) {
                            IconButton(
                                onClick = ::pickImageFile,
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AddPhotoAlternate,
                                    contentDescription = "이미지 파일 첨부",
                                    tint = AgSubText,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        if (PlatformBridge.readClipboardImage != null) {
                            IconButton(
                                onClick = { tryPasteClipboardImage() },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentPaste,
                                    contentDescription = "클립보드 이미지 붙여넣기",
                                    tint = AgSubText,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        if (live.running) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(NamiColors.Danger)
                                    .clickable { workshopRepository.cancel(characterId) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Outlined.Stop, contentDescription = "중지", tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        } else {
                            val canSend = (input.isNotBlank() || attachedImages.isNotEmpty()) && mainModel != null
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(if (canSend) AgBlue else Color(0xFFE0E4EC))
                                    .then(if (canSend) Modifier.clickable(onClick = ::submit) else Modifier),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ArrowUpward,
                                    contentDescription = "전송",
                                    tint = if (canSend) Color.White else AgSubText,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- Delete Turn Dialog (single turn vs this turn + following) ----
    deletingTurn?.let { target ->
        val idx = session.turns.indexOfFirst { it.id == target.id }
        val hasFollowing = idx >= 0 && idx < session.turns.lastIndex
        AlertDialog(
            onDismissRequest = { deletingTurn = null },
            containerColor = AgCard,
            title = { Text("대화 삭제") },
            text = {
                Text(
                    text = if (hasFollowing) {
                        "이 유저 입력과 AI 응답만 삭제할까요, 아니면 이 지점 이후의 대화까지 모두 삭제할까요?"
                    } else {
                        "이 유저 입력과 AI 응답을 삭제할까요?"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = AgInk,
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            val tid = target.id
                            deletingTurn = null
                            if (editingTurnId == tid) {
                                editingTurnId = null
                                input = ""
                            }
                            scope.launch { workshopRepository.deleteTurn(characterId, tid, deleteFollowing = false) }
                        },
                    ) {
                        Text("이 부분만 삭제", color = AgInk)
                    }
                    if (hasFollowing) {
                        TextButton(
                            onClick = {
                                val tid = target.id
                                deletingTurn = null
                                if (editingTurnId == tid) {
                                    editingTurnId = null
                                    input = ""
                                }
                                scope.launch { workshopRepository.deleteTurn(characterId, tid, deleteFollowing = true) }
                            },
                        ) {
                            Text("이후도 모두 삭제", color = NamiColors.Danger)
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingTurn = null }) { Text("취소", color = AgSubText) }
            },
        )
    }

    // ---- Preset Picker Dialog ----
    if (showPresetPicker) {
        AlertDialog(
            onDismissRequest = { showPresetPicker = false },
            containerColor = AgCard,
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
                            color = AgInk,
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
                                color = AgInk,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPresetPicker = false }) { Text("닫기", color = AgSubText) }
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
            containerColor = AgCard,
            title = { Text("열람 · 편집 권한 및 참고자료") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    groupedFields.forEach { (group, list) ->
                        Text(group, style = MaterialTheme.typography.labelLarge, color = AgBlue)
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
                                    color = AgInk,
                                    modifier = Modifier.weight(1f),
                                )
                                AgHeaderPill(
                                    text = "열람",
                                    highlighted = canView,
                                    onClick = { scope.launch { workshopRepository.toggleViewField(characterId, spec.id) } },
                                )
                                AgHeaderPill(
                                    text = "편집",
                                    highlighted = canEdit,
                                    onClick = { scope.launch { workshopRepository.toggleEditField(characterId, spec.id) } },
                                )
                            }
                        }
                    }
                    if (textRefs.isNotEmpty()) {
                        HorizontalDivider(color = AgBorder)
                        Text("참고자료 (이 캐릭터에 포함)", style = MaterialTheme.typography.labelLarge, color = AgBlue)
                        textRefs.forEach { ref ->
                            val alwaysOn = ref.activation == ReferenceActivation.Always
                            val checked = alwaysOn || ref.id in session.enabledRefIds
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(ref.name, style = MaterialTheme.typography.bodySmall, color = AgInk)
                                    if (alwaysOn) {
                                        Text("전역 항상 켜짐", style = MaterialTheme.typography.labelSmall, color = AgSubText)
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
                TextButton(onClick = { showPermissions = false }) { Text("닫기", color = AgInk) }
            },
        )
    }

    // ---- Prompt Preview Dialog ----
    previewText?.let { text ->
        AlertDialog(
            onDismissRequest = { previewText = null },
            containerColor = AgCard,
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
                        color = AgInk,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { previewText = null }) { Text("닫기", color = AgInk) }
            },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = AgCard,
            title = { Text("작업실 대화 비우기") },
            text = { Text("이 캐릭터의 작업실 대화 기록을 모두 비울까요? 이미 저장된 캐릭터 카드 내용은 그대로 유지됩니다.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        editingTurnId = null
                        scope.launch { workshopRepository.clearTurns(characterId) }
                    },
                ) { Text("비우기", color = NamiColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("취소", color = AgSubText) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AntigravityTurnBlock(
    turn: WorkshopTurn,
    isBeingEdited: Boolean,
    busy: Boolean,
    onCopyUser: () -> Unit,
    onEditUser: () -> Unit,
    onReroll: () -> Unit,
    onDelete: () -> Unit,
    onCopyReply: () -> Unit,
    onUndo: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // User message bubble + action bar directly underneath
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            UserMessageBubble(
                text = turn.command,
                imageCount = turn.imageCount,
                highlighted = isBeingEdited,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UserActionChip(icon = Icons.Outlined.ContentCopy, label = "복사", onClick = onCopyUser)
                UserActionChip(icon = Icons.Outlined.Edit, label = "편집", enabled = !busy, onClick = onEditUser)
                UserActionChip(icon = Icons.Outlined.Refresh, label = "리롤", enabled = !busy, onClick = onReroll)
                UserActionChip(icon = Icons.Outlined.DeleteOutline, label = "삭제", enabled = !busy, danger = true, onClick = onDelete)
            }
        }

        // Antigravity clean assistant response block
        val isError = turn.status == "error"
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(AgCard)
                .border(1.dp, if (isError) NamiColors.Danger else AgBorder, RoundedCornerShape(18.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (isError) NamiColors.Danger.copy(alpha = 0.12f) else AgBlueSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = null,
                        tint = if (isError) NamiColors.Danger else AgBlue,
                        modifier = Modifier.size(13.dp),
                    )
                }
                Text(
                    text = turn.modelName.ifBlank { "메인 프로세서" },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = AgInk,
                    modifier = Modifier.weight(1f),
                )
                if (!isError && turn.response.isNotBlank()) {
                    UserActionChip(icon = Icons.Outlined.ContentCopy, label = "복사", onClick = onCopyReply)
                }
            }

            if (isError) {
                Text(
                    text = turn.error ?: "요청 처리 중 오류가 발생했어요.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NamiColors.Danger,
                )
            } else {
                Text(
                    text = turn.response.ifBlank { "(응답 없음)" },
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 23.sp),
                    color = AgInk,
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
                                .background(if (e.rejected) AgSurface else AgBlueSoft)
                                .border(1.dp, if (e.rejected) AgBorder else AgBlue.copy(alpha = 0.25f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = (if (e.rejected) "되돌림 · " else "반영 · ") + e.summary,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (e.rejected) AgSubText else AgBlue,
                            )
                        }
                    }
                }
            }

            val canUndo = turn.edits.any { !it.rejected && it.beforeCardSnapshot != null }
            val metaParts = buildList {
                if (turn.inputTokens != null || turn.outputTokens != null) {
                    val inStr = buildString {
                        append("입력 ")
                        append(turn.inputTokens?.let { space.sgu.next.data.workshop.VertexPricing.formatTokens(it.toLong()) } ?: "-")
                        val c = turn.cachedTokens ?: 0
                        if (c > 0) append("(캐시 ${space.sgu.next.data.workshop.VertexPricing.formatTokens(c.toLong())})")
                    }
                    val outStr = buildString {
                        append("출력 ")
                        append(turn.outputTokens?.let { space.sgu.next.data.workshop.VertexPricing.formatTokens(it.toLong()) } ?: "-")
                        val th = turn.thoughtTokens ?: 0
                        if (th > 0) append("+사고 ${space.sgu.next.data.workshop.VertexPricing.formatTokens(th.toLong())}")
                    }
                    val costStr = turn.costUsd?.let { " / ${space.sgu.next.data.workshop.VertexPricing.formatUsd(it)}" }.orEmpty()
                    add("$inStr / $outStr$costStr")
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
                        color = AgSubText,
                        modifier = Modifier.weight(1f),
                    )
                    if (canUndo) {
                        UserActionChip(
                            icon = Icons.AutoMirrored.Outlined.Undo,
                            label = "되돌리기",
                            onClick = onUndo,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UserMessageBubble(
    text: String,
    imageCount: Int,
    highlighted: Boolean,
) {
    Column(
        modifier = Modifier
            .widthIn(max = 640.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (highlighted) AgBlueSoft else AgUserBubble)
            .border(1.dp, if (highlighted) AgBlue else AgUserBorder, RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (imageCount > 0) {
            Text(
                text = "첨부 이미지 ${imageCount}장",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = AgBlue,
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
            color = AgInk,
        )
    }
}

@Composable
private fun UserActionChip(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val fg = when {
        !enabled -> AgSubText.copy(alpha = 0.4f)
        danger -> NamiColors.Danger
        else -> AgSubText
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 7.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = fg, modifier = Modifier.size(14.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = fg)
    }
}

@Composable
private fun AgHeaderPill(
    text: String,
    icon: ImageVector? = null,
    dotColor: Color? = null,
    highlighted: Boolean = false,
    onClick: (() -> Unit)?,
) {
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (highlighted) AgBlueSoft else AgSurface)
            .border(1.dp, if (highlighted) AgBlue.copy(alpha = 0.3f) else AgBorder, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (dotColor != null) {
            Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(dotColor))
        }
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlighted) AgBlue else AgSubText,
                modifier = Modifier.size(14.dp),
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = if (highlighted) AgBlue else AgInk,
            maxLines = 1,
        )
    }
}
