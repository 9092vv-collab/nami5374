package space.sgu.next.ui.system

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import space.sgu.next.data.preset.BuiltinPromptItem
import space.sgu.next.data.preset.BuiltinPromptsCatalog
import space.sgu.next.data.preset.BuiltinPromptsRepository
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.components.SectionHeader
import space.sgu.next.ui.settings.CardPanel
import space.sgu.next.ui.theme.NamiColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuiltinPromptsScreen(
    repository: BuiltinPromptsRepository,
    onBack: () -> Unit,
) {
    val state by repository.state.collectAsState()
    val scope = rememberCoroutineScope()

    var editingItem by remember { mutableStateOf<BuiltinPromptItem?>(null) }
    var resettingItem by remember { mutableStateOf<BuiltinPromptItem?>(null) }
    var confirmResetAll by remember { mutableStateOf(false) }
    var openGroup by rememberSaveable { mutableStateOf("메인 프로세서") }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    editingItem?.let { item ->
        BuiltinPromptDetailEditor(
            item = item,
            currentValue = state.get(item.key),
            isModified = state.isOverridden(item.key),
            onSave = { nextValue ->
                scope.launch { repository.set(item.key, nextValue) }
                editingItem = null
            },
            onReset = {
                scope.launch { repository.reset(item.key) }
                editingItem = null
            },
            onBack = { editingItem = null },
        )
        return
    }

    BackHandler(onBack = onBack)

    val trimmedQuery = searchQuery.trim()
    val allGroups = remember { BuiltinPromptsCatalog.items.groupBy { it.group } }
    val filteredItems = remember(trimmedQuery) {
        if (trimmedQuery.isEmpty()) {
            emptyList()
        } else {
            BuiltinPromptsCatalog.items.filter { item ->
                item.title.contains(trimmedQuery, ignoreCase = true) ||
                    item.key.contains(trimmedQuery, ignoreCase = true) ||
                    item.group.contains(trimmedQuery, ignoreCase = true) ||
                    item.where.contains(trimmedQuery, ignoreCase = true) ||
                    item.defaultText.contains(trimmedQuery, ignoreCase = true)
            }
        }
    }

    val changedCount = state.overriddenCount

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = "내장 프롬프트",
                subtitle = if (changedCount > 0) "${changedCount}개 수정됨" else "모두 기본값",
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
            item(key = "intro") {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(
                        text = "프롬프트 프리셋 블록 외에 앱이 내부에서 조합해 붙이는 기본 문구들입니다. 항목을 눌러 전체 내용을 확인하고 원하는 문구로 바꿀 수 있습니다. [[이름]] 형태는 앱이 실제 데이터를 채워 넣는 자리 표시자입니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NamiColors.Sub,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("제목 · 키 · 내용 검색") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = NamiColors.Sub) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Outlined.Clear, contentDescription = "지우기", tint = NamiColors.Sub)
                                }
                            }
                        },
                        colors = builtinFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (trimmedQuery.isNotEmpty()) {
                item(key = "search_header") {
                    SectionHeader("검색 결과 (${filteredItems.size}개)")
                }
                items(filteredItems, key = { it.key }) { item ->
                    BuiltinPromptRowCard(
                        item = item,
                        currentText = state.get(item.key),
                        isModified = state.isOverridden(item.key),
                        showGroupTag = true,
                        onClick = { editingItem = item },
                        onRequestReset = { resettingItem = item },
                    )
                }
            } else {
                allGroups.forEach { (groupName, groupList) ->
                    val isOpen = openGroup == groupName
                    val groupModified = groupList.count { state.isOverridden(it.key) }

                    item(key = "grp_$groupName") {
                        val shape = RoundedCornerShape(14.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                .clip(shape)
                                .background(NamiColors.SurfaceMuted)
                                .clickable { openGroup = if (isOpen) "" else groupName }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = groupName,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = NamiColors.Ink,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${groupList.size}개" + if (groupModified > 0) " · ${groupModified}개 수정됨" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (groupModified > 0) NamiColors.Accent else NamiColors.Sub,
                            )
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = if (isOpen) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                                contentDescription = null,
                                tint = NamiColors.Sub,
                            )
                        }
                    }

                    if (isOpen) {
                        items(groupList, key = { it.key }) { item ->
                            BuiltinPromptRowCard(
                                item = item,
                                currentText = state.get(item.key),
                                isModified = state.isOverridden(item.key),
                                showGroupTag = false,
                                onClick = { editingItem = item },
                                onRequestReset = { resettingItem = item },
                            )
                        }
                    }
                }
            }

            if (changedCount > 0) {
                item(key = "reset_all") {
                    Spacer(Modifier.height(14.dp))
                    Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                        OutlinedButton(
                            onClick = { confirmResetAll = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(16.dp), tint = NamiColors.Danger)
                            Spacer(Modifier.width(6.dp))
                            Text("전부 기본값으로 되돌리기 (${changedCount}개)", color = NamiColors.Danger)
                        }
                    }
                }
            }
        }
    }

    resettingItem?.let { item ->
        AlertDialog(
            onDismissRequest = { resettingItem = null },
            containerColor = NamiColors.Card,
            title = { Text("기본값으로 되돌리기") },
            text = { Text("'${item.title}' 항목을 앱 기본 문구로 되돌릴까요?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val k = item.key
                        resettingItem = null
                        scope.launch { repository.reset(k) }
                    },
                ) { Text("되돌리기", color = NamiColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { resettingItem = null }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }

    if (confirmResetAll) {
        AlertDialog(
            onDismissRequest = { confirmResetAll = false },
            containerColor = NamiColors.Card,
            title = { Text("전부 기본값으로 되돌리기") },
            text = { Text("수정한 내장 프롬프트 ${changedCount}개를 모두 앱 기본 문구로 되돌릴까요?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmResetAll = false
                        scope.launch { repository.resetAll() }
                    },
                ) { Text("되돌리기", color = NamiColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmResetAll = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }
}

@Composable
private fun BuiltinPromptRowCard(
    item: BuiltinPromptItem,
    currentText: String,
    isModified: Boolean,
    showGroupTag: Boolean,
    onClick: () -> Unit,
    onRequestReset: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(shape)
            .background(NamiColors.Card)
            .border(1.dp, if (isModified) NamiColors.Accent else NamiColors.Line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                if (showGroupTag) {
                    Text(
                        text = item.group,
                        style = MaterialTheme.typography.labelSmall,
                        color = NamiColors.Sub,
                    )
                }
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = NamiColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isModified) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(NamiColors.AccentSoft)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text("수정됨", style = MaterialTheme.typography.labelSmall, color = NamiColors.Accent)
                }
                TextButton(onClick = onRequestReset) {
                    Text("되돌리기", style = MaterialTheme.typography.labelMedium, color = NamiColors.Sub)
                }
            }
        }
        if (item.where.isNotBlank()) {
            Text(
                text = item.where,
                style = MaterialTheme.typography.bodySmall,
                color = NamiColors.Sub,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (!item.warn.isNullOrBlank()) {
            Text(
                text = "주의: ${item.warn}",
                style = MaterialTheme.typography.bodySmall,
                color = NamiColors.Danger,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = currentText.take(500),
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = NamiColors.Ink,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BuiltinPromptDetailEditor(
    item: BuiltinPromptItem,
    currentValue: String,
    isModified: Boolean,
    onSave: (String) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
) {
    var draft by remember(item, currentValue) { mutableStateOf(currentValue) }

    BackHandler { onSave(draft) }

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = item.title,
                subtitle = "${item.group} · ${item.key}",
                onBack = { onSave(draft) },
                actions = {
                    if (isModified || draft != item.defaultText) {
                        IconButton(onClick = { draft = item.defaultText }) {
                            Icon(Icons.Outlined.Restore, contentDescription = "기본값 채우기", tint = NamiColors.Sub)
                        }
                    }
                    IconButton(onClick = { onSave(draft) }) {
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
            item(key = "meta") { SectionHeader("설명") }
            item(key = "meta_card") {
                CardPanel {
                    if (item.where.isNotBlank()) {
                        Text(item.where, style = MaterialTheme.typography.bodyMedium, color = NamiColors.Ink)
                    }
                    if (!item.warn.isNullOrBlank()) {
                        Text(
                            text = "주의: ${item.warn}",
                            style = MaterialTheme.typography.bodySmall,
                            color = NamiColors.Danger,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { draft = item.defaultText }) {
                            Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("기본 문구 불러오기", color = NamiColors.Ink)
                        }
                        if (isModified) {
                            OutlinedButton(onClick = onReset) {
                                Text("기본값으로 복원 후 닫기", color = NamiColors.Danger)
                            }
                        }
                    }
                }
            }

            item(key = "content_sec") { SectionHeader("프롬프트 내용") }
            item(key = "content_card") {
                CardPanel {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        minLines = 12,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        colors = builtinFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun builtinFieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedContainerColor = NamiColors.Card,
    focusedContainerColor = NamiColors.Card,
    unfocusedBorderColor = NamiColors.Line,
    focusedBorderColor = NamiColors.Ink,
)
