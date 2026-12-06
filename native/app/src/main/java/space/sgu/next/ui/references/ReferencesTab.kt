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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import space.sgu.next.data.reference.ReferenceItem
import space.sgu.next.data.reference.ReferenceKind
import space.sgu.next.data.reference.ReferenceRepository
import space.sgu.next.ui.components.EmptyPlaceholder
import space.sgu.next.ui.components.GroupedCardRow
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.theme.NamiColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReferencesTab(
    repository: ReferenceRepository,
    onSelectReference: (String) -> Unit = {},
) {
    val state by repository.state.collectAsState()
    var selectedFolderId by rememberSaveable { mutableStateOf<String?>(null) }
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(rememberTopAppBarState())

    Scaffold(
        containerColor = NamiColors.Bg,
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            NamiTopBar(
                title = "참고자료",
                subtitle = if (state.items.isEmpty()) null else "총 ${state.items.size}개",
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
