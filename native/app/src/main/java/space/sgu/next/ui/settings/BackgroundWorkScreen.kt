package space.sgu.next.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import space.sgu.next.core.platform.PlatformBridge
import space.sgu.next.data.background.BackgroundWorkRepository
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.components.SectionHeader
import space.sgu.next.ui.theme.NamiColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackgroundWorkScreen(
    repository: BackgroundWorkRepository,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val settings by repository.settings.collectAsState()
    val activeJobs by repository.activeJobs.collectAsState()
    val scope = rememberCoroutineScope()

    var tavilyKey by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var showHotkeyDialog by remember { mutableStateOf(false) }
    var hotkeyLabel by remember { mutableStateOf(PlatformBridge.hideHotkeyLabel?.invoke() ?: "Ctrl+Alt+A") }

    LaunchedEffect(repository) {
        tavilyKey = repository.getTavilyApiKey()
    }

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = "백그라운드 작업",
                subtitle = "앱이 뒤로 가거나 창을 숨겨도 작업을 이어갑니다",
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
            item(key = "sec_bg") { SectionHeader("백그라운드 실행") }
            item(key = "bg_card") {
                CardPanel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("포그라운드 서비스", style = MaterialTheme.typography.bodyLarge, color = NamiColors.Ink)
                            Text(
                                text = "작업실 · 이미지 생성 중에 알림을 유지해 OS가 백그라운드 작업을 중단하지 않게 합니다.",
                                style = MaterialTheme.typography.bodySmall,
                                color = NamiColors.Sub,
                            )
                        }
                        NamiSwitch(checked = settings.foregroundService) { v ->
                            scope.launch { repository.setForegroundService(v) }
                        }
                    }

                    HorizontalDivider(color = NamiColors.Line)

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("화면이 꺼져도 계속", style = MaterialTheme.typography.bodyLarge, color = NamiColors.Ink)
                            Text(
                                text = "작업이 진행되는 동안 CPU가 절전 상태로 잠들지 않게 붙잡아 둡니다.",
                                style = MaterialTheme.typography.bodySmall,
                                color = NamiColors.Sub,
                            )
                        }
                        NamiSwitch(checked = settings.keepAwake) { v ->
                            scope.launch { repository.setKeepAwake(v) }
                        }
                    }

                    HorizontalDivider(color = NamiColors.Line)

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("끝나면 알림", style = MaterialTheme.typography.bodyLarge, color = NamiColors.Ink)
                            Text(
                                text = "창이 숨겨져 있거나 앱 밖에 있을 때 진행 중이던 작업이 완료되면 알려 줍니다.",
                                style = MaterialTheme.typography.bodySmall,
                                color = NamiColors.Sub,
                            )
                        }
                        NamiSwitch(checked = settings.notifyOnComplete) { v ->
                            scope.launch { repository.setNotifyOnComplete(v) }
                        }
                    }
                }
            }

            if (PlatformBridge.isDesktop && PlatformBridge.setHideHotkey != null) {
                item(key = "sec_pc") { SectionHeader("PC 백그라운드 창 숨기기 · 보이기") }
                item(key = "pc_card") {
                    CardPanel {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "글로벌 단축키: $hotkeyLabel",
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = NamiColors.Ink,
                                )
                                Text(
                                    text = "어디서든 누르면 창을 작업표시줄에서도 숨기고 시스템 트레이에서 백그라운드 작업을 계속 수행합니다. 다시 누르면 맨 앞으로 돌아옵니다.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NamiColors.Sub,
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { showHotkeyDialog = true }) {
                                Icon(Icons.Outlined.Keyboard, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("단축키 변경", color = NamiColors.Ink)
                            }
                            if (PlatformBridge.toggleWindowVisible != null) {
                                OutlinedButton(onClick = { PlatformBridge.toggleWindowVisible?.invoke() }) {
                                    Text("지금 트레이로 숨기기", color = NamiColors.Ink)
                                }
                            }
                        }
                    }
                }
            }

            item(key = "sec_active") { SectionHeader("현재 진행 중인 작업 (${activeJobs.size}개)") }
            item(key = "active_card") {
                CardPanel {
                    if (activeJobs.isEmpty()) {
                        Text(
                            text = "현재 실행 중인 백그라운드 작업이 없어요.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NamiColors.Sub,
                        )
                    } else {
                        activeJobs.forEachIndexed { idx, job ->
                            if (idx > 0) HorizontalDivider(color = NamiColors.Line)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = job.title,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = NamiColors.Ink,
                                )
                                if (job.detail.isNotBlank()) {
                                    Text(job.detail, style = MaterialTheme.typography.bodySmall, color = NamiColors.Sub)
                                }
                                if (job.total > 0) {
                                    LinearProgressIndicator(
                                        progress = { (job.done.toFloat() / job.total.toFloat()).coerceIn(0f, 1f) },
                                        color = NamiColors.Accent,
                                        trackColor = NamiColors.SurfaceMuted,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Text(
                                        text = "${job.done} / ${job.total}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NamiColors.Sub,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "sec_search") { SectionHeader("웹 검색") }
            item(key = "search_card") {
                CardPanel {
                    OutlinedTextField(
                        value = tavilyKey,
                        onValueChange = { v ->
                            tavilyKey = v
                            scope.launch { repository.setTavilyApiKey(v) }
                        },
                        label = { Text("검색 API 키 (Tavily, 선택)") },
                        placeholder = { Text("tvly-… (비워 두면 기본 검색 사용)") },
                        singleLine = true,
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showKey = !showKey }) {
                                Icon(
                                    imageVector = if (showKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = if (showKey) "숨기기" else "표시",
                                )
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = NamiColors.Card,
                            focusedContainerColor = NamiColors.Card,
                            unfocusedBorderColor = NamiColors.Line,
                            focusedBorderColor = NamiColors.Ink,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "작업실에서 웹 검색을 사용할 때 공식 모델 내장 검색 외에 앱 자체 검색이 필요하면 Tavily API 키를 우선 사용합니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NamiColors.Sub,
                    )
                }
            }
        }
    }

    if (showHotkeyDialog) {
        HideHotkeyDialog(
            currentLabel = hotkeyLabel,
            onApply = { mods, vk ->
                PlatformBridge.setHideHotkey?.invoke(mods, vk)
                hotkeyLabel = PlatformBridge.hideHotkeyLabel?.invoke() ?: hotkeyLabel
                showHotkeyDialog = false
            },
            onDismiss = { showHotkeyDialog = false },
        )
    }
}

@Composable
private fun HideHotkeyDialog(
    currentLabel: String,
    onApply: (mods: Int, vk: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var mods by remember { mutableIntStateOf(0) }
    var vk by remember { mutableIntStateOf(0) }
    val focusRequester = remember { FocusRequester() }
    val modifierKeys = remember { setOf(16, 17, 18, 20, 157, 524) }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    fun formatCombo(m: Int, k: Int): String = buildString {
        if (m and 2 != 0) append("Ctrl+")
        if (m and 1 != 0) append("Alt+")
        if (m and 4 != 0) append("Shift+")
        append(PlatformBridge.keyNameOf?.invoke(k) ?: "#$k")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NamiColors.Card,
        title = { Text("숨기기 · 보이기 단축키") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("현재 단축키: $currentLabel", style = MaterialTheme.typography.bodyMedium, color = NamiColors.Sub)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .border(2.dp, NamiColors.Ink, RoundedCornerShape(16.dp))
                        .focusRequester(focusRequester)
                        .focusable()
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
                            val code = PlatformBridge.vkOfKeyEvent?.invoke(e) ?: 0
                            if (code != 0 && code !in modifierKeys) {
                                mods = (if (e.isCtrlPressed) 2 else 0) or
                                    (if (e.isAltPressed) 1 else 0) or
                                    (if (e.isShiftPressed) 4 else 0)
                                vk = code
                            }
                            true
                        }
                        .padding(vertical = 22.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (vk == 0) "여기를 클릭하고 새 단축키를 누르세요" else formatCombo(mods, vk),
                        style = MaterialTheme.typography.titleMedium,
                        color = if (vk == 0) NamiColors.Sub else NamiColors.Ink,
                    )
                }
                Text(
                    text = "Ctrl · Alt · Shift 중 하나 이상과 일반 키를 함께 눌러 주세요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NamiColors.Sub,
                )
                TextButton(onClick = { onApply(3, 65) }) {
                    Text("기본값 (Ctrl+Alt+A)으로 복원", color = NamiColors.Accent)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = vk != 0 && mods != 0,
                onClick = { onApply(mods, vk) },
            ) {
                Text("저장", color = if (vk != 0 && mods != 0) NamiColors.Ink else NamiColors.Sub)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소", color = NamiColors.Sub) }
        },
    )
}
