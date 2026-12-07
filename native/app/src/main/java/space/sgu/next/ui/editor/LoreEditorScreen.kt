package space.sgu.next.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonObject
import space.sgu.next.data.character.CardFields
import space.sgu.next.ui.components.GroupedCardRow
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.components.SectionHeader
import space.sgu.next.ui.settings.CardPanel
import space.sgu.next.ui.settings.NamiSwitch
import space.sgu.next.ui.settings.SelectChip
import space.sgu.next.ui.theme.NamiColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LoreEditorScreen(
    entry: JsonObject,
    folders: List<JsonObject>,
    onSave: (JsonObject) -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
) {
    val isFolder = CardFields.isLoreFolder(entry)
    var name by remember(entry) { mutableStateOf(CardFields.loreName(entry)) }
    var keys by remember(entry) { mutableStateOf(CardFields.loreKeysText(entry, "keys")) }
    var secondKeys by remember(entry) { mutableStateOf(CardFields.loreKeysText(entry, "secondary_keys")) }
    var content by remember(entry) { mutableStateOf(CardFields.str(entry, "content")) }
    var folderKey by remember(entry) { mutableStateOf(CardFields.str(entry, "folder").ifBlank { null }) }
    var alwaysActive by remember(entry) { mutableStateOf(CardFields.bool(entry, "constant")) }
    var selective by remember(entry) { mutableStateOf(CardFields.bool(entry, "selective")) }
    var useRegex by remember(entry) { mutableStateOf(CardFields.bool(entry, "use_regex")) }
    var caseSensitive by remember(entry) { mutableStateOf(CardFields.loreCaseSensitive(entry)) }
    var orderText by remember(entry) { mutableStateOf(CardFields.loreInsertOrder(entry).toString()) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun saveAndExit() {
        val updated = CardFields.buildLoreEntry(
            base = entry,
            name = name.trim(),
            keys = keys,
            secondKeys = secondKeys,
            content = content,
            folderKey = folderKey,
            alwaysActive = alwaysActive,
            selective = selective,
            useRegex = useRegex,
            caseSensitive = caseSensitive,
            insertOrder = orderText.trim().toIntOrNull() ?: 100,
        )
        onSave(updated)
        onBack()
    }

    BackHandler(onBack = ::saveAndExit)

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = if (isFolder) "로어북 폴더" else "로어북 항목",
                subtitle = name.ifBlank { if (isFolder) "새 폴더" else "이름 없음" },
                onBack = ::saveAndExit,
                actions = {
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Outlined.Delete, contentDescription = "삭제", tint = NamiColors.Danger)
                    }
                    IconButton(onClick = ::saveAndExit) {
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
            item(key = "sec_basic") { SectionHeader("기본 정보") }
            item(key = "basic_card") {
                CardPanel {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(if (isFolder) "폴더 이름" else "항목 이름 (코멘트)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedBorderColor = NamiColors.Line,
                            focusedBorderColor = NamiColors.Ink,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (!isFolder) {
                        OutlinedTextField(
                            value = keys,
                            onValueChange = { keys = it },
                            label = { Text("활성화 키 (쉼표로 구분)") },
                            placeholder = { Text("예: 은빛 숲, 엘프, 경계", color = NamiColors.Sub) },
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = NamiColors.Line,
                                focusedBorderColor = NamiColors.Ink,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        AnimatedVisibility(visible = selective) {
                            OutlinedTextField(
                                value = secondKeys,
                                onValueChange = { secondKeys = it },
                                label = { Text("보조 키 (선택적 활성화, 쉼표 구분)") },
                                colors = OutlinedTextFieldDefaults.colors(
                                    unfocusedBorderColor = NamiColors.Line,
                                    focusedBorderColor = NamiColors.Ink,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        OutlinedTextField(
                            value = orderText,
                            onValueChange = { orderText = it },
                            label = { Text("삽입 순서 (Insertion Order)") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = NamiColors.Line,
                                focusedBorderColor = NamiColors.Ink,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        if (folders.isNotEmpty()) {
                            Text("소속 폴더", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SelectChip(
                                    label = "폴더 없음",
                                    selected = folderKey == null,
                                    onClick = { folderKey = null },
                                )
                                folders.forEach { folder ->
                                    val fk = CardFields.loreFolderKey(folder)
                                    SelectChip(
                                        label = CardFields.loreName(folder).ifBlank { "폴더" },
                                        selected = folderKey == fk,
                                        onClick = { folderKey = fk },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "sec_flags") { SectionHeader("활성화 옵션") }
            item(key = "flag_always") {
                val total = if (isFolder) 1 else 4
                GroupedCardRow(
                    index = 0,
                    total = total,
                    title = "항상 활성화 (Constant)",
                    subtitle = if (isFolder) "폴더 안 모든 항목의 항상 활성화 상태를 한 번에 바꿉니다." else "키워드와 관계없이 항상 프롬프트에 포함합니다.",
                    trailing = { NamiSwitch(checked = alwaysActive) { alwaysActive = it } },
                )
            }
            if (!isFolder) {
                item(key = "flag_selective") {
                    GroupedCardRow(
                        index = 1,
                        total = 4,
                        title = "선택적 (Selective)",
                        subtitle = "기본 키와 보조 키가 모두 일치할 때만 활성화합니다.",
                        trailing = { NamiSwitch(checked = selective) { selective = it } },
                    )
                }
                item(key = "flag_regex") {
                    GroupedCardRow(
                        index = 2,
                        total = 4,
                        title = "정규식 사용 (Use Regex)",
                        subtitle = "키를 정규표현식으로 평가합니다.",
                        trailing = { NamiSwitch(checked = useRegex) { useRegex = it } },
                    )
                }
                item(key = "flag_case") {
                    GroupedCardRow(
                        index = 3,
                        total = 4,
                        title = "대소문자 구분",
                        trailing = { NamiSwitch(checked = caseSensitive) { caseSensitive = it } },
                    )
                }

                item(key = "sec_content") { SectionHeader("내용 (${content.length}자)") }
                item(key = "content_card") {
                    CardPanel {
                        OutlinedTextField(
                            value = content,
                            onValueChange = { content = it },
                            placeholder = { Text("로어북 본문을 입력하세요", color = NamiColors.Sub) },
                            minLines = 8,
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = NamiColors.Line,
                                focusedBorderColor = NamiColors.Ink,
                            ),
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
            title = { Text(if (isFolder) "로어북 폴더 삭제" else "로어북 항목 삭제") },
            text = {
                Text(
                    if (isFolder) "폴더만 삭제되며, 안에 있던 항목들은 폴더 밖으로 이동합니다."
                    else "이 로어북 항목을 삭제할까요?",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDelete()
                        onBack()
                    },
                ) { Text("삭제", color = NamiColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }
}
