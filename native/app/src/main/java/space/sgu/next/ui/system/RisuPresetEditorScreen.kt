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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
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
import space.sgu.next.data.preset.RisuToggleDef
import space.sgu.next.data.preset.RisuToggleMatch
import space.sgu.next.data.preset.RisuToggleParser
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

    // Toggle preview values & magnifier inspector state
    val toggleValues = remember { mutableStateMapOf<String, Int>() }
    var inspectingToggleKey by remember { mutableStateOf<String?>(null) }
    var showTogglePreview by remember { mutableStateOf(false) }
    var showFullPreview by remember { mutableStateOf(false) }
    var showCleanEmptyDialog by remember { mutableStateOf(false) }

    val curPreset = preset

    val parsedToggles = remember(curPreset) {
        if (curPreset != null) RisuToggleParser.parseToggles(curPreset) else emptyList()
    }
    val allToggleMatches = remember(curPreset) {
        if (curPreset != null) RisuToggleParser.scanAllMatches(curPreset) else emptyList()
    }

    // Full-screen toggle-evaluated prompt preview
    if (showFullPreview && curPreset != null) {
        RisuEvaluatedPromptPreview(
            preset = curPreset,
            toggleValues = toggleValues.toMap(),
            onBack = { showFullPreview = false },
        )
        return
    }

    // Full-screen toggle inspector (Image 1)
    inspectingToggleKey?.let { tKey ->
        val p = curPreset
        val def = parsedToggles.firstOrNull { it.key == tKey }
        if (p != null && def != null) {
            RisuToggleInspectorView(
                toggle = def,
                matches = RisuToggleParser.matchesForToggle(allToggleMatches, tKey),
                toggleValues = toggleValues.toMap(),
                onEditMatch = { match, newRaw ->
                    preset = RisuToggleParser.replaceMatch(p, match, newRaw)
                    dirty = true
                },
                onDeleteMatch = { match ->
                    preset = RisuToggleParser.replaceMatch(p, match, "")
                    dirty = true
                },
                onBack = { inspectingToggleKey = null },
            )
            return
        } else {
            inspectingToggleKey = null
        }
    }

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

            if (parsedToggles.isNotEmpty()) {
                item(key = "sec_parsed_toggles") {
                    SectionHeader("토글 목록 (${parsedToggles.size}개) · 돋보기로 적용 위치 보기")
                }
                items(parsedToggles, key = { "toggle_${it.key}" }) { tDef ->
                    val hitCount = RisuToggleParser.matchesForToggle(allToggleMatches, tDef.key).size
                    val selectedVal = toggleValues[tDef.key] ?: 0
                    val shape = RoundedCornerShape(16.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(shape)
                            .background(NamiColors.Card)
                            .border(1.dp, NamiColors.Line, shape)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = tDef.label,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = NamiColors.Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            val pillShape = RoundedCornerShape(50)
                            Row(
                                modifier = Modifier
                                    .clip(pillShape)
                                    .background(NamiColors.Pill)
                                    .clickable { inspectingToggleKey = tDef.key }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = "토글 위치 보기",
                                    tint = NamiColors.Sub,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "${hitCount}곳",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = NamiColors.Ink,
                                )
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            tDef.options.forEachIndexed { idx, optLabel ->
                                val isSel = selectedVal == idx
                                val chipShape = RoundedCornerShape(50)
                                Box(
                                    modifier = Modifier
                                        .clip(chipShape)
                                        .background(if (isSel) NamiColors.Pill else Color.Transparent)
                                        .clickable { toggleValues[tDef.key] = idx }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(
                                        text = optLabel,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal,
                                        ),
                                        color = if (isSel) NamiColors.Ink else NamiColors.Sub,
                                    )
                                }
                            }
                        }
                    }
                }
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
                val toggleSnapshot = toggleValues.toMap()
                val rawEmptyCount = RisuToggleParser.countEmptyBlocks(curPreset, null)
                val evalEmptyCount = RisuToggleParser.countEmptyBlocks(curPreset, toggleSnapshot)
                val badgeCount = if (showTogglePreview) evalEmptyCount else rawEmptyCount

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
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
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SelectChip(
                            label = "토글 반영 프롬 표시",
                            selected = showTogglePreview,
                            onClick = { showTogglePreview = !showTogglePreview },
                        )
                        OutlinedButton(
                            onClick = { showFullPreview = true },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp),
                        ) {
                            Text("전체 프롬 미리보기", style = MaterialTheme.typography.labelMedium, color = NamiColors.Ink)
                        }
                        OutlinedButton(
                            enabled = rawEmptyCount > 0 || evalEmptyCount > 0,
                            onClick = { showCleanEmptyDialog = true },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp),
                        ) {
                            Text(
                                text = if (badgeCount > 0) "비어있는 블록 지우기 ($badgeCount)" else "비어있는 블록 지우기",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (badgeCount > 0) NamiColors.Danger else NamiColors.Sub,
                            )
                        }
                    }
                }
            }

            itemsIndexed(items) { idx, item ->
                val shape = RoundedCornerShape(16.dp)
                val textKey = RisuPresetCodec.textKey(item)
                val title = item.string("name").ifBlank { RisuPresetCodec.typeLabel(item) }
                val roleInfo = item.string("role").takeIf(String::isNotBlank)?.let { " · ${RisuPresetCodec.roleLabel(it)}" }.orEmpty()
                val rawText = textKey?.let { item.string(it) }.orEmpty()
                val evalText = if (showTogglePreview && textKey != null) {
                    RisuToggleParser.evaluateText(rawText, toggleValues.toMap())
                } else {
                    rawText
                }
                val isEffectivelyEmpty = textKey != null && evalText.isBlank()
                val lenInfo = when {
                    textKey == null -> ""
                    showTogglePreview && isEffectivelyEmpty -> " · 비어있음 (토글 OFF)"
                    showTogglePreview -> " · ${evalText.length}자 (원본 ${rawText.length}자)"
                    rawText.isBlank() -> " · 비어있음"
                    else -> " · ${rawText.length}자"
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 3.dp)
                        .clip(shape)
                        .background(if (isEffectivelyEmpty) NamiColors.SurfaceMuted else NamiColors.Card)
                        .border(1.dp, NamiColors.Line, shape)
                        .then(if (textKey != null) Modifier.clickable { editingTextIndex = idx } else Modifier)
                        .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(vertical = 4.dp)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = if (isEffectivelyEmpty) NamiColors.Sub else NamiColors.Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${RisuPresetCodec.typeLabel(item)}$roleInfo$lenInfo",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isEffectivelyEmpty) NamiColors.Danger.copy(alpha = 0.75f) else NamiColors.Sub,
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
                    if (showTogglePreview && textKey != null && evalText.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 10.dp, bottom = 4.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(NamiColors.SurfaceMuted)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = evalText,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = NamiColors.Ink,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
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

    if (showCleanEmptyDialog && curPreset != null) {
        val snap = toggleValues.toMap()
        val rawEmpty = RisuToggleParser.countEmptyBlocks(curPreset, null)
        val evalEmpty = RisuToggleParser.countEmptyBlocks(curPreset, snap)
        AlertDialog(
            onDismissRequest = { showCleanEmptyDialog = false },
            containerColor = NamiColors.Card,
            title = { Text("비어있는 블록 지우기") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "삭제할 범위를 선택하세요. (챗·로어북·캐시 같은 특수 블록은 유지됩니다)",
                        style = MaterialTheme.typography.bodySmall,
                        color = NamiColors.Sub,
                    )
                    OutlinedButton(
                        enabled = rawEmpty > 0,
                        onClick = {
                            val (next, removed) = RisuToggleParser.removeEmptyBlocks(curPreset, null)
                            preset = next
                            if (removed > 0) {
                                dirty = true
                                statusMsg = "본문이 비어있는 블록 ${removed}개를 지웠어요."
                            }
                            showCleanEmptyDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "본문이 완전히 빈 블록만 삭제 (${rawEmpty}개)",
                            color = if (rawEmpty > 0) NamiColors.Ink else NamiColors.Sub,
                        )
                    }
                    OutlinedButton(
                        enabled = evalEmpty > 0,
                        onClick = {
                            val (next, removed) = RisuToggleParser.removeEmptyBlocks(curPreset, snap)
                            preset = next
                            if (removed > 0) {
                                dirty = true
                                statusMsg = "현재 토글 기준 빈 블록 ${removed}개를 지웠어요."
                            }
                            showCleanEmptyDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "현재 토글 반영 시 빈 블록 모두 삭제 (${evalEmpty}개)",
                            color = if (evalEmpty > 0) NamiColors.Danger else NamiColors.Sub,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCleanEmptyDialog = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RisuToggleInspectorView(
    toggle: RisuToggleDef,
    matches: List<RisuToggleMatch>,
    toggleValues: Map<String, Int>,
    onEditMatch: (RisuToggleMatch, String) -> Unit,
    onDeleteMatch: (RisuToggleMatch) -> Unit,
    onBack: () -> Unit,
) {
    // null = 전체, Int = specific option index (0, 1, 2, ...)
    var selectedFilter by remember(toggle.key) { mutableStateOf<Int?>(null) }
    var editingMatch by remember { mutableStateOf<RisuToggleMatch?>(null) }
    var deletingMatch by remember { mutableStateOf<RisuToggleMatch?>(null) }

    BackHandler {
        when {
            editingMatch != null -> editingMatch = null
            deletingMatch != null -> deletingMatch = null
            else -> onBack()
        }
    }

    val evalValues = remember(toggleValues, toggle.key, selectedFilter) {
        if (selectedFilter == null) toggleValues
        else toggleValues + (toggle.key to selectedFilter!!)
    }

    // Sort active ("지금 포함") matches and groups to the very top so selecting a toggle option
    // immediately surfaces the matching blocks first.
    val grouped = remember(matches, evalValues) {
        val evaluated = matches.map { m -> m to RisuToggleParser.evaluateCondition(m.condition, evalValues) }
        evaluated
            .groupBy { it.first.blockName }
            .entries
            .map { (name, list) ->
                val sortedList = list.sortedByDescending { it.second }
                name to sortedList
            }
            .sortedByDescending { (_, list) -> list.any { it.second } }
    }

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = toggle.label,
                subtitle = "toggle_${toggle.key} · ${matches.size}곳",
                onBack = onBack,
            )
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = pad.calculateTopPadding()),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Option filter chips: 전체 | 0 · OFF | 1 · ON (or 0 · User | 1 · Char ...)
            item(key = "filter_chips") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val allSelected = selectedFilter == null
                    val pillShape = RoundedCornerShape(50)
                    Box(
                        modifier = Modifier
                            .clip(pillShape)
                            .background(if (allSelected) NamiColors.Ink else NamiColors.Pill)
                            .clickable { selectedFilter = null }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = "전체",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (allSelected) NamiColors.Card else NamiColors.Ink,
                        )
                    }
                    toggle.options.forEachIndexed { idx, opt ->
                        val isSel = selectedFilter == idx
                        Box(
                            modifier = Modifier
                                .clip(pillShape)
                                .background(if (isSel) NamiColors.Ink else NamiColors.Pill)
                                .clickable { selectedFilter = idx }
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = "$idx · $opt",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isSel) NamiColors.Card else NamiColors.Ink,
                            )
                        }
                    }
                }
            }

            if (matches.isEmpty()) {
                item(key = "no_matches") {
                    EmptyPlaceholder(
                        icon = Icons.Outlined.Search,
                        title = "이 토글을 사용하는 {{#if_pure}} 블록이 없어요",
                        description = "프롬프트 본문에 {{#if_pure {{? {{getglobalvar::toggle_${toggle.key}}}=1}}}} 형태로 작성하면 여기에 자동으로 표시됩니다.",
                    )
                }
            } else {
                grouped.forEach { (blockName, blockMatches) ->
                    item(key = "hdr_$blockName") {
                        Text(
                            text = blockName,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = NamiColors.Sub,
                            modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                        )
                    }
                    items(blockMatches, key = { (m, _) -> "${m.blockIndex}_${m.fieldKey}_${m.startIndex}_${m.endIndex}" }) { (match, active) ->
                        val cardShape = RoundedCornerShape(16.dp)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(cardShape)
                                .background(NamiColors.Card)
                                .border(1.dp, if (active) NamiColors.Accent.copy(alpha = 0.45f) else NamiColors.Line, cardShape)
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (active) NamiColors.Accent.copy(alpha = 0.14f) else NamiColors.Pill)
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = if (active) "지금 포함" else "지금 빠짐",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (active) NamiColors.Accent else NamiColors.Sub,
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                IconButton(
                                    onClick = { editingMatch = match },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(Icons.Outlined.Edit, contentDescription = "수정", tint = NamiColors.Sub, modifier = Modifier.size(18.dp))
                                }
                                IconButton(
                                    onClick = { deletingMatch = match },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "삭제", tint = NamiColors.Sub, modifier = Modifier.size(18.dp))
                                }
                            }

                            SelectionContainer {
                                Text(
                                    text = match.rawText,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = if (active) NamiColors.Ink else NamiColors.Sub,
                                )
                            }
                        }
                    }
                }
            }

            item(key = "footer_hint") {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "칩의 숫자는 RisuAI가 토글 값으로 쓰는 번호예요(0 = 첫 번째). 선택지를 고르면 다른 토글은 미리보기에서 켜 둔 그대로 두고 계산해요. 수정·삭제는 프리셋에 바로 반영되고, 편집기에서 .risup으로 저장해야 파일에 남아요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = NamiColors.Sub,
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    editingMatch?.let { match ->
        var draft by remember(match) { mutableStateOf(match.rawText) }
        AlertDialog(
            onDismissRequest = { editingMatch = null },
            containerColor = NamiColors.Card,
            title = { Text("토글 블록 수정 · ${match.blockName}") },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    minLines = 8,
                    maxLines = 18,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = NamiColors.Card,
                        focusedContainerColor = NamiColors.Card,
                        unfocusedBorderColor = NamiColors.Line,
                        focusedBorderColor = NamiColors.Ink,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val updated = draft
                        editingMatch = null
                        onEditMatch(match, updated)
                    },
                ) { Text("반영", color = NamiColors.Ink) }
            },
            dismissButton = {
                TextButton(onClick = { editingMatch = null }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }

    deletingMatch?.let { match ->
        AlertDialog(
            onDismissRequest = { deletingMatch = null },
            containerColor = NamiColors.Card,
            title = { Text("토글 블록 삭제") },
            text = { Text("'${match.blockName}'에서 이 {{#if_pure}} 블록을 삭제할까요?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deletingMatch = null
                        onDeleteMatch(match)
                    },
                ) { Text("삭제", color = NamiColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { deletingMatch = null }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RisuEvaluatedPromptPreview(
    preset: JsonObject,
    toggleValues: Map<String, Int>,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val items = remember(preset) { RisuPresetCodec.items(preset) }
    val evaluatedBlocks = remember(preset, toggleValues) {
        if (items.isNotEmpty()) {
            items.mapNotNull { item ->
                val title = item.string("name").ifBlank { RisuPresetCodec.typeLabel(item) }
                val role = item.string("role").takeIf(String::isNotBlank)?.let { RisuPresetCodec.roleLabel(it) }
                val textKey = RisuPresetCodec.textKey(item)
                if (textKey != null) {
                    val eval = RisuToggleParser.evaluateText(item.string(textKey), toggleValues)
                    if (eval.isBlank()) null else Triple(title, role ?: RisuPresetCodec.typeLabel(item), eval)
                } else {
                    Triple(title, RisuPresetCodec.typeLabel(item), "[${RisuPresetCodec.typeLabel(item)}]")
                }
            }
        } else {
            listOf("mainPrompt" to "메인 프롬프트", "jailbreak" to "탈옥 프롬프트", "globalNote" to "글로벌 노트")
                .mapNotNull { (k, label) ->
                    val eval = RisuToggleParser.evaluateText(preset.string(k), toggleValues)
                    if (eval.isBlank()) null else Triple(label, k, eval)
                }
        }
    }
    val totalChars = remember(evaluatedBlocks) { evaluatedBlocks.sumOf { it.third.length } }
    val estTokens = (totalChars / 3).coerceAtLeast(if (totalChars > 0) 1 else 0)

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = "토글 반영 전체 프롬프트",
                subtitle = "활성 블록 ${evaluatedBlocks.size}개 · ${totalChars}자 · 예상 약 ${estTokens}토큰",
                onBack = onBack,
            )
        },
    ) { pad ->
        if (evaluatedBlocks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = pad.calculateTopPadding(), start = 24.dp, end = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "현재 토글 설정으로 출력되는 프롬프트가 없어요.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NamiColors.Sub,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = pad.calculateTopPadding()),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(evaluatedBlocks) { idx, (title, badge, body) ->
                    val shape = RoundedCornerShape(14.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(NamiColors.Card)
                            .border(1.dp, NamiColors.Line, shape)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "${idx + 1}. $title",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = NamiColors.Ink,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "$badge · ${body.length}자",
                                style = MaterialTheme.typography.labelSmall,
                                color = NamiColors.Sub,
                            )
                        }
                        SelectionContainer {
                            Text(
                                text = body,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = NamiColors.Ink,
                            )
                        }
                    }
                }
            }
        }
    }
}

