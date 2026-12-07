package space.sgu.next.ui.references

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import space.sgu.next.data.reference.DuplicateSummary
import space.sgu.next.data.reference.ReferenceItem
import space.sgu.next.data.reference.ReferenceKind
import space.sgu.next.data.reference.ReferenceRepository
import androidx.activity.compose.BackHandler
import space.sgu.next.ui.components.EmptyPlaceholder
import space.sgu.next.ui.components.GroupedCardRow
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.theme.NamiColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReferencesTab(
    repository: ReferenceRepository,
    onSelectReference: (String) -> Unit = {},
    onBack: (() -> Unit)? = null,
) {
    if (onBack != null) {
        BackHandler(onBack = onBack)
    }
    val state by repository.state.collectAsState()
    val scope = rememberCoroutineScope()
    var selectedFolderId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDedup by remember { mutableStateOf(false) }
    var dedupBusy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(rememberTopAppBarState())

    Scaffold(
        containerColor = NamiColors.Bg,
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            NamiTopBar(
                title = "참고자료",
                subtitle = if (state.items.isEmpty()) null else "총 ${state.items.size}개",
                onBack = onBack,
                scrollBehavior = scrollBehavior,
            )
        },
    ) { pad ->
        if (state.loading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = pad.calculateTopPadding()),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = NamiColors.Ink)
            }
            return@Scaffold
        }

        val validFolderId = selectedFolderId?.takeIf { id -> state.folders.any { it.id == id } }
        val visibleItems = if (validFolderId == null) {
            state.items
        } else {
            state.items.filter { it.folderId == validFolderId }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = pad.calculateTopPadding()),
            contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp),
        ) {
            if (state.duplicates.hasDuplicates) {
                item(key = "duplicate_banner") {
                    DuplicateBanner(
                        duplicates = state.duplicates,
                        busy = dedupBusy,
                        onCleanClick = { confirmDedup = true },
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }

            if (!statusMessage.isNullOrBlank()) {
                item(key = "status_msg") {
                    Text(
                        text = statusMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = NamiColors.Sub,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
            }

            if (state.folders.isNotEmpty()) {
                item(key = "folder_chips") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FolderChip(
                            label = "전체",
                            selected = validFolderId == null,
                            onClick = { selectedFolderId = null },
                        )
                        state.folders.forEach { folder ->
                            FolderChip(
                                label = folder.name,
                                selected = validFolderId == folder.id,
                                onClick = { selectedFolderId = folder.id },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }

            if (visibleItems.isEmpty()) {
                item(key = "empty") {
                    EmptyPlaceholder(
                        icon = Icons.Outlined.CollectionsBookmark,
                        title = "아직 참고자료가 없어요",
                        description = "저장된 참고자료가 여기에 표시됩니다.",
                    )
                }
            } else {
                itemsIndexed(visibleItems, key = { _, item -> item.id }) { index, item ->
                    GroupedCardRow(
                        index = index,
                        total = visibleItems.size,
                        title = item.name,
                        subtitle = buildSubtitle(item),
                        icon = iconFor(item.kind),
                        trailing = { ActivationBadge(label = item.activation.label) },
                        onClick = { onSelectReference(item.id) },
                    )
                }
            }
        }
    }

    if (confirmDedup) {
        val dup = state.duplicates
        AlertDialog(
            onDismissRequest = { if (!dedupBusy) confirmDedup = false },
            containerColor = NamiColors.Card,
            title = { Text("중복 참고자료 정리") },
            text = {
                Text(
                    buildString {
                        append("같은 이름의 중복 항목을 정리할까요?\n")
                        if (dup.duplicateFolderCount > 0) append("• 중복 폴더 ${dup.duplicateFolderCount}개 병합\n")
                        if (dup.duplicateItemCount > 0) append("• 중복 참고자료 ${dup.duplicateItemCount}개 제거\n")
                        append("\n가장 최신 항목과 본문 파일은 그대로 유지됩니다.")
                    },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !dedupBusy,
                    onClick = {
                        dedupBusy = true
                        confirmDedup = false
                        scope.launch {
                            val result = repository.deduplicate()
                            dedupBusy = false
                            statusMessage = "중복 정리 완료: 폴더 ${result.duplicateFolderCount}개 병합 · 자료 ${result.duplicateItemCount}개 제거"
                        }
                    },
                ) {
                    Text("정리하기", color = NamiColors.Ink)
                }
            },
            dismissButton = {
                TextButton(enabled = !dedupBusy, onClick = { confirmDedup = false }) {
                    Text("취소", color = NamiColors.Sub)
                }
            },
        )
    }
}

@Composable
private fun DuplicateBanner(
    duplicates: DuplicateSummary,
    busy: Boolean,
    onCleanClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(shape)
            .background(NamiColors.AccentSoft)
            .border(1.dp, NamiColors.Accent.copy(alpha = 0.35f), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.CleaningServices,
            contentDescription = null,
            tint = NamiColors.Accent,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "중복된 참고자료가 ${duplicates.total}개 감지됐어요",
                style = MaterialTheme.typography.labelLarge,
                color = NamiColors.Ink,
            )
            Text(
                text = "폴더 ${duplicates.duplicateFolderCount}개 · 자료 ${duplicates.duplicateItemCount}개",
                style = MaterialTheme.typography.bodySmall,
                color = NamiColors.Sub,
            )
        }
        TextButton(enabled = !busy, onClick = onCleanClick) {
            Text(if (busy) "정리 중…" else "중복 정리", color = NamiColors.Ink)
        }
    }
}

private fun iconFor(kind: ReferenceKind): ImageVector = when (kind) {
    ReferenceKind.Text -> Icons.Outlined.Description
    ReferenceKind.Persona -> Icons.Outlined.Face
    ReferenceKind.Image -> Icons.Outlined.Image
    ReferenceKind.File -> Icons.Outlined.AttachFile
}

private fun buildSubtitle(item: ReferenceItem): String = buildString {
    append(item.kind.label)
    if (item.note.isNotBlank()) {
        append(" · ")
        append(item.note.trim())
    }
}

@Composable
private fun FolderChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) NamiColors.Ink else NamiColors.Card)
            .border(1.dp, if (selected) NamiColors.Ink else NamiColors.Line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) NamiColors.Card else NamiColors.Ink,
        )
    }
}

@Composable
private fun ActivationBadge(label: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(NamiColors.Pill)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = NamiColors.Sub,
        )
    }
}
