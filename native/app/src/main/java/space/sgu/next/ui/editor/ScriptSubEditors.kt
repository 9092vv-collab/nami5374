package space.sgu.next.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import space.sgu.next.data.character.CardFields
import space.sgu.next.ui.components.GroupedCardRow
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.components.SectionHeader
import space.sgu.next.ui.settings.CardPanel
import space.sgu.next.ui.settings.NamiSwitch
import space.sgu.next.ui.settings.SelectChip
import space.sgu.next.ui.theme.NamiColors

// ---------- 정규식 스크립트 편집 ----------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RegexEditorScreen(
    regex: JsonObject,
    onSave: (JsonObject) -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
) {
    var comment by remember(regex) { mutableStateOf(CardFields.str(regex, "comment")) }
    var type by remember(regex) { mutableStateOf(CardFields.str(regex, "type").ifBlank { "editdisplay" }) }
    var inPat by remember(regex) { mutableStateOf(CardFields.str(regex, "in")) }
    var outRep by remember(regex) { mutableStateOf(CardFields.str(regex, "out")) }
    var flag by remember(regex) { mutableStateOf(CardFields.str(regex, "flag").ifBlank { "g" }) }
    var ableFlag by remember(regex) { mutableStateOf(CardFields.bool(regex, "ableFlag")) }
    var disabled by remember(regex) { mutableStateOf(CardFields.bool(regex, "disabled")) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun saveAndExit() {
        onSave(
            CardFields.buildRegex(
                base = regex,
                comment = comment,
                inPattern = inPat,
                outReplace = outRep,
                type = type,
                flag = flag,
                ableFlag = ableFlag,
                disabled = disabled,
            ),
        )
        onBack()
    }

    BackHandler(onBack = ::saveAndExit)

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = "정규식 스크립트",
                subtitle = comment.ifBlank { CardFields.regexTypeLabel(type) },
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
            item(key = "sec_info") { SectionHeader("기본 설정") }
            item(key = "info_card") {
                CardPanel {
                    OutlinedTextField(
                        value = comment,
                        onValueChange = { comment = it },
                        label = { Text("이름 (코멘트)") },
                        singleLine = true,
                        colors = fieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("수정 대상 (Type)", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CardFields.REGEX_TYPES.forEach { (k, label) ->
                            SelectChip(label = label, selected = type == k, onClick = { type = k })
                        }
                    }
                }
            }

            item(key = "sec_pattern") { SectionHeader("패턴 · 치환") }
            item(key = "pattern_card") {
                CardPanel {
                    OutlinedTextField(
                        value = inPat,
                        onValueChange = { inPat = it },
                        label = { Text("IN (정규식 패턴)") },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        minLines = 3,
                        colors = fieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = outRep,
                        onValueChange = { outRep = it },
                        label = { Text("OUT (치환 결과)") },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        minLines = 5,
                        colors = fieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = flag,
                        onValueChange = { flag = it },
                        label = { Text("플래그 (예: g, gi, gms)") },
                        singleLine = true,
                        colors = fieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item(key = "sec_flags") { SectionHeader("옵션") }
            item(key = "able_flag") {
                GroupedCardRow(
                    index = 0,
                    total = 2,
                    title = "커스텀 플래그 사용 (ableFlag)",
                    trailing = { NamiSwitch(checked = ableFlag) { ableFlag = it } },
                )
            }
            item(key = "disabled_flag") {
                GroupedCardRow(
                    index = 1,
                    total = 2,
                    title = "비활성화",
                    trailing = { NamiSwitch(checked = disabled) { disabled = it } },
                )
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = NamiColors.Card,
            title = { Text("정규식 삭제") },
            text = { Text("이 정규식 스크립트를 삭제할까요?") },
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

// ---------- 트리거 스크립트 편집 (Lua / V2) ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TriggerEditorScreen(
    initial: CardFields.TriggerData,
    onSave: (CardFields.TriggerData) -> Unit,
    onBack: () -> Unit,
) {
    var mode by remember(initial) { mutableStateOf(initial.mode) }
    var code by remember(initial) { mutableStateOf(initial.code) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun trySave(): Boolean {
        if (mode == CardFields.TriggerMode.V2 && code.isNotBlank() && CardFields.parseTriggerV2(code) == null) {
            errorMsg = "V2 트리거는 올바른 JSON 배열 또는 객체 형식이어야 합니다."
            return false
        }
        errorMsg = null
        onSave(CardFields.TriggerData(mode, code))
        return true
    }

    BackHandler {
        if (trySave()) onBack()
    }

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = "트리거 스크립트",
                subtitle = if (mode == CardFields.TriggerMode.Lua) "Lua 모드" else "V2 JSON 모드",
                onBack = { if (trySave()) onBack() },
                actions = {
                    IconButton(onClick = { if (trySave()) onBack() }) {
                        Icon(Icons.Outlined.Check, contentDescription = "저장", tint = NamiColors.Accent)
                    }
                },
            )
        },
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = pad.calculateTopPadding(), start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectChip(
                    label = "Lua",
                    selected = mode == CardFields.TriggerMode.Lua,
                    onClick = { mode = CardFields.TriggerMode.Lua; errorMsg = null },
                )
                SelectChip(
                    label = "V2 JSON",
                    selected = mode == CardFields.TriggerMode.V2,
                    onClick = { mode = CardFields.TriggerMode.V2; errorMsg = null },
                )
            }
            if (!errorMsg.isNullOrBlank()) {
                Text(errorMsg.orEmpty(), style = MaterialTheme.typography.bodySmall, color = NamiColors.Danger)
            }
            OutlinedTextField(
                value = code,
                onValueChange = { code = it; errorMsg = null },
                placeholder = {
                    Text(
                        if (mode == CardFields.TriggerMode.Lua) "function onOutput(triggerId) ... end"
                        else "[{\"comment\": \"...\", \"type\": \"manual\", ...}]",
                        color = NamiColors.Sub,
                    )
                },
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                colors = fieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
        }
    }
}

// ---------- Bias 편집 ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BiasEditorScreen(
    initialRows: List<CardFields.BiasRow>,
    onSave: (List<CardFields.BiasRow>) -> Unit,
    onBack: () -> Unit,
) {
    val rows = remember(initialRows) { mutableStateListOf<CardFields.BiasRow>().apply { addAll(initialRows) } }
    var newText by remember { mutableStateOf("") }
    var newVal by remember { mutableStateOf("0") }

    fun saveAndExit() {
        onSave(rows.toList())
        onBack()
    }

    BackHandler(onBack = ::saveAndExit)

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = "Bias",
                subtitle = "${rows.size}개 항목",
                onBack = ::saveAndExit,
                actions = {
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
            contentPadding = PaddingValues(bottom = 40.dp),
        ) {
            item(key = "add_card") {
                SectionHeader("항목 추가")
                CardPanel {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newText,
                            onValueChange = { newText = it },
                            label = { Text("토큰 / 단어") },
                            singleLine = true,
                            colors = fieldColors(),
                            modifier = Modifier.weight(2f),
                        )
                        OutlinedTextField(
                            value = newVal,
                            onValueChange = { newVal = it },
                            label = { Text("가중치") },
                            singleLine = true,
                            colors = fieldColors(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Button(
                        enabled = newText.isNotBlank(),
                        onClick = {
                            val v = newVal.trim().toDoubleOrNull() ?: 0.0
                            rows.add(CardFields.BiasRow(newText, v))
                            newText = ""
                            newVal = "0"
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("추가")
                    }
                }
            }

            item(key = "sec_list") { SectionHeader("등록된 Bias (${rows.size}개)") }
            itemsIndexed(rows) { index, row ->
                GroupedCardRow(
                    index = index,
                    total = rows.size,
                    title = row.text,
                    subtitle = "가중치 ${row.value}",
                    trailing = {
                        IconButton(onClick = { rows.removeAt(index) }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "삭제", tint = NamiColors.Danger)
                        }
                    },
                )
            }
        }
    }
}

// ---------- 온보딩 편집 ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingEditorScreen(
    initial: JsonObject,
    onSave: (JsonObject) -> Unit,
    onBack: () -> Unit,
) {
    var enabled by remember(initial) { mutableStateOf(CardFields.bool(initial, "enabled")) }
    var mode by remember(initial) { mutableStateOf(CardFields.str(initial, "mode").ifBlank { "form" }) }
    var title by remember(initial) { mutableStateOf(CardFields.str(initial, "title")) }
    var description by remember(initial) { mutableStateOf(CardFields.str(initial, "description")) }
    var floatingButton by remember(initial) { mutableStateOf(CardFields.bool(initial, "floatingButton")) }
    var html by remember(initial) { mutableStateOf(CardFields.str(initial, "html")) }
    val questions = remember(initial) {
        mutableStateListOf<JsonObject>().apply {
            addAll(((initial["questions"] as? JsonArray)?.mapNotNull { it as? JsonObject }).orEmpty())
        }
    }

    fun saveAndExit() {
        val updated = JsonObject(
            initial + mapOf(
                "enabled" to JsonPrimitive(enabled),
                "mode" to JsonPrimitive(mode),
                "title" to JsonPrimitive(title),
                "description" to JsonPrimitive(description),
                "floatingButton" to JsonPrimitive(floatingButton),
                "html" to JsonPrimitive(html),
                "questions" to JsonArray(questions.toList()),
            ),
        )
        onSave(updated)
        onBack()
    }

    BackHandler(onBack = ::saveAndExit)

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = "온보딩",
                subtitle = if (enabled) "활성화 · ${if (mode == "html") "HTML" else "폼 (${questions.size}문항)"}" else "꺼짐",
                onBack = ::saveAndExit,
                actions = {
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
            item(key = "sec_base") { SectionHeader("온보딩 설정") }
            item(key = "sw_enabled") {
                GroupedCardRow(
                    index = 0,
                    total = 2,
                    title = "온보딩 사용",
                    trailing = { NamiSwitch(checked = enabled) { enabled = it } },
                )
            }
            item(key = "sw_float") {
                GroupedCardRow(
                    index = 1,
                    total = 2,
                    title = "플로팅 버튼 표시",
                    trailing = { NamiSwitch(checked = floatingButton) { floatingButton = it } },
                )
            }

            item(key = "mode_card") {
                Spacer(Modifier.height(8.dp))
                CardPanel {
                    Text("온보딩 방식", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SelectChip(label = "폼 질문 (Form)", selected = mode != "html", onClick = { mode = "form" })
                        SelectChip(label = "커스텀 HTML", selected = mode == "html", onClick = { mode = "html" })
                    }
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("제목") },
                        singleLine = true,
                        colors = fieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("설명") },
                        minLines = 2,
                        colors = fieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (mode == "html") {
                item(key = "html_card") {
                    SectionHeader("커스텀 HTML")
                    CardPanel {
                        OutlinedTextField(
                            value = html,
                            onValueChange = { html = it },
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            minLines = 10,
                            colors = fieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            } else {
                item(key = "sec_q") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SectionHeader("질문 목록 (${questions.size}개)", modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = { questions.add(CardFields.newOnboardingQuestion(questions.size + 1)) }) {
                            Icon(Icons.Outlined.Add, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("질문 추가", color = NamiColors.Ink)
                        }
                    }
                }
                itemsIndexed(questions) { idx, q ->
                    Spacer(Modifier.height(8.dp))
                    CardPanel {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("질문 ${idx + 1}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            IconButton(onClick = { questions.removeAt(idx) }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "질문 삭제", tint = NamiColors.Danger)
                            }
                        }
                        OutlinedTextField(
                            value = CardFields.str(q, "title"),
                            onValueChange = { v -> questions[idx] = JsonObject(q + ("title" to JsonPrimitive(v))) },
                            label = { Text("질문 제목") },
                            singleLine = true,
                            colors = fieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = CardFields.str(q, "varName"),
                                onValueChange = { v -> questions[idx] = JsonObject(q + ("varName" to JsonPrimitive(v))) },
                                label = { Text("변수명") },
                                singleLine = true,
                                colors = fieldColors(),
                                modifier = Modifier.weight(1f),
                            )
                            val qType = CardFields.str(q, "type").ifBlank { "single" }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                listOf("single" to "단일", "multi" to "복수", "text" to "입력").forEach { (k, lbl) ->
                                    SelectChip(
                                        label = lbl,
                                        selected = qType == k,
                                        onClick = { questions[idx] = JsonObject(q + ("type" to JsonPrimitive(k))) },
                                    )
                                }
                            }
                        }
                        if (CardFields.str(q, "type") != "text") {
                            OutlinedTextField(
                                value = CardFields.onboardingOptionsText(q),
                                onValueChange = { csv -> questions[idx] = CardFields.withOnboardingOptions(q, csv) },
                                label = { Text("선택지 (쉼표로 구분)") },
                                singleLine = true,
                                colors = fieldColors(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedContainerColor = NamiColors.Card,
    focusedContainerColor = NamiColors.Card,
    unfocusedBorderColor = NamiColors.Line,
    focusedBorderColor = NamiColors.Ink,
)
