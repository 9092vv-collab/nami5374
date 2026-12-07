package space.sgu.next.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import space.sgu.next.data.workshop.RequestLogEntry
import space.sgu.next.data.workshop.RequestLogRepository
import space.sgu.next.ui.components.EmptyPlaceholder
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.theme.NamiColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RequestLogsScreen(
    repository: RequestLogRepository,
    onBack: () -> Unit,
) {
    val entries by repository.entries.collectAsState()
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var expandedId by remember { mutableStateOf<String?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var copyNotice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { repository.refresh() }
    LaunchedEffect(copyNotice) {
        if (copyNotice != null) {
            delay(1800)
            copyNotice = null
        }
    }

    BackHandler {
        if (showClearConfirm) showClearConfirm = false else onBack()
    }

    val fmt = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = "요청 기록",
                subtitle = copyNotice ?: "최근 AI 요청 전체 형식 및 응답 로그 (${entries.size}건)",
                onBack = onBack,
                actions = {
                    if (entries.isNotEmpty()) {
                        IconButton(onClick = { showClearConfirm = true }) {
                            Icon(Icons.Outlined.DeleteSweep, contentDescription = "전체 삭제", tint = NamiColors.Danger)
                        }
                    }
                },
            )
        },
    ) { pad ->
        if (entries.isEmpty()) {
            EmptyPlaceholder(
                icon = Icons.Outlined.ContentCopy,
                title = "저장된 요청 기록이 없어요",
                description = "작업실에서 AI와 대화하면 보낸 전체 요청 형식과 AI 답변 로그가 여기에 자동으로 기록됩니다.",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(pad),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(pad),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(entries, key = { it.id }) { entry ->
                    val expanded = expandedId == entry.id
                    RequestLogCard(
                        entry = entry,
                        timeText = fmt.format(Date(entry.timestamp)),
                        expanded = expanded,
                        onToggle = { expandedId = if (expanded) null else entry.id },
                        onCopyRequest = {
                            clipboard.setText(AnnotatedString(entry.requestPayload))
                            copyNotice = "요청 전문을 클립보드에 복사했어요."
                        },
                        onCopyResponse = {
                            val text = entry.responseText.ifBlank { entry.error.orEmpty() }
                            clipboard.setText(AnnotatedString(text))
                            copyNotice = "AI 응답을 클립보드에 복사했어요."
                        },
                        onDelete = { scope.launch { repository.delete(entry.id) } },
                    )
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = NamiColors.Card,
            title = { Text("요청 기록 전체 삭제") },
            text = { Text("저장된 요청 기록 ${entries.size}건을 모두 삭제할까요?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        scope.launch { repository.clearAll() }
                    },
                ) { Text("삭제", color = NamiColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }
}

@Composable
private fun RequestLogCard(
    entry: RequestLogEntry,
    timeText: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    onCopyRequest: () -> Unit,
    onCopyResponse: () -> Unit,
    onDelete: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val hasError = !entry.error.isNullOrBlank()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(NamiColors.Card)
            .border(1.dp, if (hasError) NamiColors.Danger.copy(alpha = 0.5f) else NamiColors.Line, shape)
            .clickable { onToggle() }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${entry.characterName.ifBlank { "프로젝트" }} · ${entry.modelName}",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = NamiColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$timeText · ${entry.providerName} · ${String.format("%.1fs", entry.durationMs / 1000.0)}" +
                        if (hasError) " · 오류" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hasError) NamiColors.Danger else NamiColors.Sub,
                )
            }
            IconButton(onClick = onCopyRequest, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = "요청 복사", tint = NamiColors.Ink, modifier = Modifier.size(16.dp))
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.Delete, contentDescription = "삭제", tint = NamiColors.Sub, modifier = Modifier.size(16.dp))
            }
        }

        if (expanded) {
            HorizontalDivider(color = NamiColors.Line)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("보낸 요청 전체", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = NamiColors.Ink)
                OutlinedButton(onClick = onCopyRequest) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("요청 복사", color = NamiColors.Ink)
                }
            }
            SelectionContainer {
                Text(
                    text = entry.requestPayload.ifBlank { "(비어 있음)" },
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = NamiColors.Ink,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(NamiColors.SurfaceMuted)
                        .padding(10.dp),
                )
            }

            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (hasError) "AI 응답 / 오류 로그" else "AI 응답 로그",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = if (hasError) NamiColors.Danger else NamiColors.Ink,
                )
                OutlinedButton(onClick = onCopyResponse) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("응답 복사", color = NamiColors.Ink)
                }
            }
            if (hasError) {
                Text(
                    text = "오류: ${entry.error}",
                    style = MaterialTheme.typography.bodySmall,
                    color = NamiColors.Danger,
                )
            }
            SelectionContainer {
                Text(
                    text = entry.responseText.ifBlank { "(응답 텍스트 없음)" },
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = NamiColors.Ink,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(NamiColors.SurfaceMuted)
                        .padding(10.dp),
                )
            }
        }
    }
}
