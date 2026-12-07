package space.sgu.next.ui.system

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Tune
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import space.sgu.next.core.platform.PlatformBridge
import space.sgu.next.core.storage.AtomicFileStore
import space.sgu.next.core.storage.string
import space.sgu.next.data.preset.RisuPresetCodec
import space.sgu.next.ui.components.EmptyPlaceholder
import space.sgu.next.ui.components.GroupedCardRow
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.components.SectionHeader
import space.sgu.next.ui.editor.TextFieldEditorScreen
import space.sgu.next.ui.settings.CardPanel
import space.sgu.next.ui.settings.SelectChip
import space.sgu.next.ui.theme.NamiColors

/**
 * Standalone RisuAI `.risup` / `.risupreset` / `.json` preset editor.
 *
 * Strictly opens, edits, and exports RisuAI preset files — does NOT import them into SGU workshop presets.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RisuPresetEditorScreen(
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()

    var preset by remember { mutableStateOf<JsonObject?>(null) }
    var sourceFileName by remember { mutableStateOf("") }
    var dirty by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    var editingTextIndex by remember { mutableStateOf<Int?>(null) }
    var editingLegacyField by remember { mutableStateOf<String?>(null) }
    var retypeTargetIndex by remember { mutableStateOf<Int?>(null) }
    var deleteTargetIndex by remember { mutableStateOf<Int?>(null) }

    val curPreset = preset

    // Full-screen text editor for template block text / innerFormat
    editingTextIndex?.let { idx ->
        val p = curPreset
        val items = if (p != null) RisuPresetCodec.items(p) else emptyList()
        val item = items.getOrNull(idx)
        val key = item?.let(RisuPresetCodec::textKey)
        if (p != null && item != null && key != null) {
            val title = item.string("name").ifBlank { RisuPresetCodec.typeLabel(item) }
            TextFieldEditorScreen(
                title = title,
                hint = if (key == "innerFormat") "RisuAI {{slot}} 감싸는 포맷(innerFormat)을 편집합니다." else "RisuAI 프롬프트 블록 본문을 편집합니다.",
                initialValue = item.string(key),
                monospace = true,
                onSave = { nextText ->
                    val updatedList = items.toMutableList().apply {
                        this[idx] = JsonObject(item + (key to JsonPrimitive(nextText)))
                    }
                    preset = RisuPresetCodec.withItems(p, updatedList)
                    dirty = true
                },
                onBack = { editingTextIndex = null },
            )
            return
        } else {
            editingTextIndex = null
        }
    }

    // Full-screen editor for legacy top-level fields (mainPrompt, jailbreak, globalNote, customPromptTemplateToggle)
    editingLegacyField?.let { fieldKey ->
        val p = curPreset
        if (p != null) {
            val title = when (fieldKey) {
                "mainPrompt" -> "메인 프롬프트"
                "jailbreak" -> "탈옥 프롬프트"
                "globalNote" -> "글로벌 노트"
                "customPromptTemplateToggle" -> "커스텀 프롬프트 토글"
                else -> fieldKey
            }
            TextFieldEditorScreen(
                title = title,
                initialValue = p.string(fieldKey),
                monospace = true,
                onSave = { nextText ->
                    preset = JsonObject(p + (fieldKey to JsonPrimitive(nextText)))
                    dirty = true
                },
                onBack = { editingLegacyField = null },
            )
            return
        } else {
            editingLegacyField = null
        }
    }

    BackHandler(onBack = onBack)

    fun pickAndOpenFile() {
        PlatformBridge.pickFileToOpen?.invoke("RisuAI 프리셋 열기 (.risup · .risupreset · .json)", "*.risup;*.risupreset;*.json") { file ->
            if (file == null) return@invoke
            scope.launch {
                runCatching {
                    val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                    RisuPresetCodec.decode(bytes, file.name)
                }.onSuccess { decoded ->
                    preset = decoded
                    sourceFileName = file.name
                    dirty = false
                    statusMsg = "'${file.name}' 파일을 열었어요."
                }.onFailure { t ->
                    statusMsg = "열기 실패: ${t.message}"
                }
            }
        }
    }

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = "RisuAI 프리셋 편집기",
                subtitle = if (curPreset == null) ".risup · .risupreset · .json 독립 편집"
                else "${curPreset.string("name").ifBlank { sourceFileName.ifBlank { "프리셋" } }}${if (dirty) " · 수정됨" else ""}",
                onBack = onBack,
                actions = {
                    if (PlatformBridge.pickFileToOpen != null) {
                        IconButton(onClick = ::pickAndOpenFile) {
                            Icon(Icons.Outlined.FileOpen, contentDescription = "파일 열기", tint = NamiColors.Ink)
                        }
                    }
                },
            )
        },
    ) { pad ->
        if (curPreset == null) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = pad.calculateTopPadding()),
                contentPadding = PaddingValues(bottom = 40.dp),
            ) {
                item(key = "empty") {
                    EmptyPlaceholder(
                        icon = Icons.Outlined.EditNote,
                        title = "열려 있는 RisuAI 프리셋이 없어요",
                        description = ".risup, .risupreset, .json 파일을 열어 프롬프트 템플릿과 토글을 직접 편집하고 다시 저장할 수 있습니다.",
                    )
                }
                if (PlatformBridge.pickFileToOpen != null) {
                    item(key = "open_btn") {
                        CardPanel {
                            Button(
                                onClick = ::pickAndOpenFile,
                                colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Outlined.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("RisuAI 프리셋 파일 열기")
                            }
                            if (!statusMsg.isNullOrBlank()) {
                                Text(statusMsg.orEmpty(), style = MaterialTheme.typography.bodySmall, color = NamiColors.Danger)
                            }
                        }
                    }
                }
            }
            return@Scaffold
        }

        val items = RisuPresetCodec.items(curPreset)
        var nameInput by remember(curPreset) { mutableStateOf(curPreset.string("name")) }
        val baseExportName = nameInput.trim().ifBlank { sourceFileName.substringBeforeLast('.').ifBlank { "preset" } }
            .replace(Regex("[^\\w가-힣-]+"), "_")

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = pad.calculateTopPadding()),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            item(key = "sec_meta") { SectionHeader("프리셋 기본 정보") }
            item(key = "meta_card") {
                CardPanel {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = nameInput,
                            onValueChange = { nameInput = it },
                            label = { Text("프리셋 이름") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = NamiColors.Line,
                                focusedBorderColor = NamiColors.Ink,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            enabled = nameInput != curPreset.string("name"),
                            onClick = {
                                preset = JsonObject(curPreset + ("name" to JsonPrimitive(nameInput.trim())))
                                dirty = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                        ) { Text("적용") }
                    }
                }
            }

            item(key = "sec_toggles") { SectionHeader("커스텀 프롬프트 토글 · 기본 프롬프트") }
            item(key = "row_custom_toggle") {
                val toggleText = curPreset.string("customPromptTemplateToggle")
                GroupedCardRow(
                    index = 0,
                    total = if (items.isEmpty()) 4 else 1,
                    title = "커스텀 프롬프트 토글 정의",
                    subtitle = if (toggleText.isBlank()) "비어 있음" else "${toggleText.lines().count { it.isNotBlank() }}줄 (${toggleText.length}자)",
                    onClick = { editingLegacyField = "customPromptTemplateToggle" },
                )
            }

            if (items.isEmpty()) {
                listOf(
                    "mainPrompt" to "메인 프롬프트",
                    "jailbreak" to "탈옥 프롬프트",
                    "globalNote" to "글로벌 노트",
                ).forEachIndexed { i, (k, label) ->
                    item(key = "legacy_$k") {
                        GroupedCardRow(
                            index = i + 1,
                            total = 4,
                            title = label,
                            subtitle = "${curPreset.string(k).length}자",
                            onClick = { editingLegacyField = k },
                        )
                    }
                }
            }

            item(key = "sec_items") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionHeader("프롬프트 템플릿 블록 (${items.size}개)", modifier = Modifier.weight(1f))
                    OutlinedButton(
                        onClick = {
                            val next = items + RisuPresetCodec.newPlainBlock()
                            preset = RisuPresetCodec.withItems(curPreset, next)
                            dirty = true
                            editingTextIndex = next.lastIndex
                        },
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("텍스트 블록 추가", color = NamiColors.Ink)
                    }
                }
            }

            itemsIndexed(items) { idx, item ->
                val shape = RoundedCornerShape(16.dp)
                val textKey = RisuPresetCodec.textKey(item)
                val title = item.string("name").ifBlank { RisuPresetCodec.typeLabel(item) }
                val roleInfo = item.string("role").takeIf(String::isNotBlank)?.let { " · ${RisuPresetCodec.roleLabel(it)}" }.orEmpty()
                val lenInfo = textKey?.let { " · ${item.string(it).length}자" }.orEmpty()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 3.dp)
                        .clip(shape)
                        .background(NamiColors.Card)
                        .border(1.dp, NamiColors.Line, shape)
                        .then(if (textKey != null) Modifier.clickable { editingTextIndex = idx } else Modifier)
                        .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(vertical = 4.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = NamiColors.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${RisuPresetCodec.typeLabel(item)}$roleInfo$lenInfo",
                            style = MaterialTheme.typography.bodySmall,
                            color = NamiColors.Sub,
                        )
                    }
                    IconButton(onClick = { retypeTargetIndex = idx }) {
                        Icon(Icons.Outlined.Tune, contentDescription = "이름·타입 변경", tint = NamiColors.Sub)
                    }
                    IconButton(
                        enabled = idx > 0,
                        onClick = {
                            val next = items.toMutableList().apply {
                                val tmp = this[idx]; this[idx] = this[idx - 1]; this[idx - 1] = tmp
                            }
                            preset = RisuPresetCodec.withItems(curPreset, next)
                            dirty = true
                        },
                    ) {
                        Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "위로", tint = NamiColors.Sub)
                    }
                    IconButton(
                        enabled = idx < items.lastIndex,
                        onClick = {
                            val next = items.toMutableList().apply {
                                val tmp = this[idx]; this[idx] = this[idx + 1]; this[idx + 1] = tmp
                            }
                            preset = RisuPresetCodec.withItems(curPreset, next)
                            dirty = true
                        },
                    ) {
                        Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "아래로", tint = NamiColors.Sub)
                    }
                    IconButton(onClick = { deleteTargetIndex = idx }) {
                        Icon(Icons.Outlined.Delete, contentDescription = "삭제", tint = NamiColors.Danger)
                    }
                }
            }

            if (PlatformBridge.pickFileToSave != null) {
                item(key = "sec_save") { SectionHeader("파일로 내보내기") }
                item(key = "save_card") {
                    CardPanel {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = {
                                    PlatformBridge.pickFileToSave?.invoke(".risup으로 저장", "${baseExportName}.risup") { file ->
                                        if (file == null) return@invoke
                                        scope.launch {
                                            runCatching {
                                                val bytes = RisuPresetCodec.encodeRisup(curPreset)
                                                AtomicFileStore.writeBytesAtomic(file, bytes)
                                            }.onSuccess {
                                                dirty = false
                                                statusMsg = "'${file.name}'으로 저장했어요."
                                            }.onFailure { t ->
                                                statusMsg = "저장 실패: ${t.message}"
                                            }
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                            ) {
                                Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(".risup으로 저장")
                            }

                            OutlinedButton(
                                onClick = {
                                    PlatformBridge.pickFileToSave?.invoke("JSON으로 저장", "${baseExportName}.json") { file ->
                                        if (file == null) return@invoke
                                        scope.launch {
                                            runCatching {
                                                val bytes = RisuPresetCodec.encodeJson(curPreset)
                                                AtomicFileStore.writeBytesAtomic(file, bytes)
                                            }.onSuccess {
                                                dirty = false
                                                statusMsg = "'${file.name}'으로 저장했어요."
                                            }.onFailure { t ->
                                                statusMsg = "저장 실패: ${t.message}"
                                            }
                                        }
                                    }
                                },
                            ) {
                                Text("JSON으로 저장", color = NamiColors.Ink)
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

    retypeTargetIndex?.let { idx ->
        val p = curPreset ?: return@let
        val items = RisuPresetCodec.items(p)
        val item = items.getOrNull(idx) ?: return@let
        var name by remember(item) { mutableStateOf(item.string("name")) }
        var type by remember(item) { mutableStateOf(item.string("type").ifBlank { "plain" }) }
        var type2 by remember(item) { mutableStateOf(item.string("type2").ifBlank { "normal" }) }
        var role by remember(item) { mutableStateOf(item.string("role").ifBlank { "system" }) }

        AlertDialog(
            onDismissRequest = { retypeTargetIndex = null },
            containerColor = NamiColors.Card,
            title = { Text("블록 이름 · 타입") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("블록 이름") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("타입", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        (RisuPresetCodec.TYPES + if (item.string("type") == "cot") listOf("cot" to "CoT") else emptyList()).forEach { (k, lbl) ->
                            SelectChip(label = lbl, selected = type == k, onClick = { type = k })
                        }
                    }
                    if (type in setOf("plain", "jailbreak", "cot")) {
                        Text("특수 타입", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RisuPresetCodec.SPECIAL.forEach { (k, lbl) ->
                                SelectChip(label = lbl, selected = type2 == k, onClick = { type2 = k })
                            }
                        }
                        Text("역할", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("system" to "시스템", "user" to "유저", "bot" to "봇").forEach { (k, lbl) ->
                                SelectChip(label = lbl, selected = role == k, onClick = { role = k })
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val updated = RisuPresetCodec.retype(item, name.trim(), type, type2, role)
                        val next = items.toMutableList().apply { this[idx] = updated }
                        preset = RisuPresetCodec.withItems(p, next)
                        dirty = true
                        retypeTargetIndex = null
                    },
                ) { Text("저장", color = NamiColors.Ink) }
            },
            dismissButton = {
                TextButton(onClick = { retypeTargetIndex = null }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }

    deleteTargetIndex?.let { idx ->
        val p = curPreset ?: return@let
        val items = RisuPresetCodec.items(p)
        val item = items.getOrNull(idx) ?: return@let
        val label = item.string("name").ifBlank { RisuPresetCodec.typeLabel(item) }
        AlertDialog(
            onDismissRequest = { deleteTargetIndex = null },
            containerColor = NamiColors.Card,
            title = { Text("블록 삭제") },
            text = { Text("'$label' 블록을 RisuAI 프리셋에서 삭제할까요?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        preset = RisuPresetCodec.withItems(p, items.filterIndexed { i, _ -> i != idx })
                        dirty = true
                        deleteTargetIndex = null
                    },
                ) { Text("삭제", color = NamiColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTargetIndex = null }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }
}
