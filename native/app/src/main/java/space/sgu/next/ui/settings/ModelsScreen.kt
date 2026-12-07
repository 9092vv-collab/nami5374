package space.sgu.next.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Sync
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import space.sgu.next.data.api.ApiCatalog
import space.sgu.next.data.api.ApiConnectionClient
import space.sgu.next.data.api.ApiRepository
import space.sgu.next.data.api.ConnectionCheckResult
import space.sgu.next.ui.components.EmptyPlaceholder
import space.sgu.next.ui.components.GroupedCardRow
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.components.SectionHeader
import space.sgu.next.ui.theme.NamiColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ModelsScreen(
    apiRepository: ApiRepository,
    onOpenModel: (String) -> Unit,
    onOpenProviders: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val state by apiRepository.state.collectAsState()
    val scope = rememberCoroutineScope()
    val vertexProviders = state.providers.filter { it.isVertex }
    val procs = state.processors

    fun roleTag(modelId: String): String? = when (modelId) {
        procs.mainModelId -> "메인"
        procs.mainFallbackModelId -> "메인 폴백"
        else -> null
    }

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = "모델",
                subtitle = "Vertex AI 모델 등록 및 파라미터 설정",
                onBack = onBack,
            )
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = pad.calculateTopPadding()),
            contentPadding = PaddingValues(bottom = 40.dp),
        ) {
            if (vertexProviders.isNotEmpty()) {
                item(key = "sec_quick_add") { SectionHeader("Vertex 모델 빠른 추가") }
                vertexProviders.forEach { vp ->
                    item(key = "qa_${vp.id}") {
                        val existing = state.modelsForProvider(vp.id)
                        CardPanel {
                            Text(vp.name, style = MaterialTheme.typography.titleSmall, color = NamiColors.Ink)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ApiCatalog.vertexModels.forEach { spec ->
                                    val reg = existing.firstOrNull { it.modelId == spec.id }
                                    SelectChip(
                                        label = if (reg != null) "${spec.label} ✓" else "+ ${spec.label}",
                                        selected = reg != null,
                                        onClick = {
                                            if (reg != null) {
                                                onOpenModel(reg.id)
                                            } else {
                                                scope.launch {
                                                    apiRepository.addModel(vp.id, spec.id, spec.label)
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "sec_models") { SectionHeader("등록된 모델 (${state.models.size}개)") }
            if (state.models.isEmpty()) {
                item(key = "empty") {
                    EmptyPlaceholder(
                        icon = Icons.Outlined.Memory,
                        title = "등록된 모델이 없어요",
                        description = if (vertexProviders.isEmpty()) {
                            "먼저 프로바이더에서 Vertex AI를 추가해 주세요."
                        } else {
                            "위에서 Hydrogen, Neon, Argon, Carbon 중 사용할 모델을 추가하세요."
                        },
                    )
                    if (vertexProviders.isEmpty()) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            OutlinedButton(onClick = onOpenProviders) {
                                Text("프로바이더 추가하러 가기", color = NamiColors.Ink)
                            }
                        }
                    }
                }
            } else {
                state.models.forEachIndexed { index, model ->
                    item(key = model.id) {
                        val provName = state.provider(model.providerId)?.name ?: "프로바이더 없음"
                        val tag = roleTag(model.id)
                        val subtitle = buildString {
                            append(provName)
                            append(" · ")
                            append(model.modelId)
                            if (tag != null) append(" · [$tag]")
                        }
                        GroupedCardRow(
                            index = index,
                            total = state.models.size,
                            title = model.name,
                            subtitle = subtitle,
                            icon = Icons.Outlined.Memory,
                            onClick = { onOpenModel(model.id) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ModelDetailScreen(
    modelId: String,
    apiRepository: ApiRepository,
    connectionClient: ApiConnectionClient,
    testPrompt: () -> String = { "Reply with the single word: OK" },
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val state by apiRepository.state.collectAsState()
    val model = state.model(modelId)
    val provider = model?.let { state.provider(it.providerId) }
    val scope = rememberCoroutineScope()

    if (model == null) {
        Scaffold(
            containerColor = NamiColors.Bg,
            topBar = { NamiTopBar(title = "모델", onBack = onBack) },
        ) { pad ->
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
                Text("모델을 찾을 수 없어요.", color = NamiColors.Sub)
            }
        }
        return
    }

    var nameInput by remember(model.id, model.name) { mutableStateOf(model.name) }
    var maxContextInput by remember(model.id, model.maxContext) { mutableStateOf(model.maxContext.toString()) }
    var maxTokensInput by remember(model.id, model.maxTokens) { mutableStateOf(model.maxTokens.toString()) }
    var tempInput by remember(model.id, model.temperature) { mutableStateOf(model.temperature?.toString().orEmpty()) }
    var topPInput by remember(model.id, model.topP) { mutableStateOf(model.topP?.toString().orEmpty()) }
    var topKInput by remember(model.id, model.topK) { mutableStateOf(model.topK?.toString().orEmpty()) }
    var budgetInput by remember(model.id, model.thinkingBudget) { mutableStateOf(model.thinkingBudget?.toString().orEmpty()) }

    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<ConnectionCheckResult?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = model.name,
                subtitle = "${provider?.name ?: "프로바이더"} · ${model.modelId}",
                onBack = onBack,
                actions = {
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Outlined.Delete, contentDescription = "모델 삭제", tint = NamiColors.Danger)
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
            item(key = "sec_id") { SectionHeader("모델 선택") }
            item(key = "id_card") {
                CardPanel {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = nameInput,
                            onValueChange = { nameInput = it },
                            label = { Text("표시 이름") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = NamiColors.Line,
                                focusedBorderColor = NamiColors.Ink,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            enabled = nameInput.trim().isNotEmpty() && nameInput.trim() != model.name,
                            onClick = { scope.launch { apiRepository.updateModel(model.id, name = nameInput) } },
                            colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                        ) {
                            Text("저장")
                        }
                    }

                    if (provider?.isVertex == true) {
                        Text("Vertex 모델 (4종)", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ApiCatalog.vertexModels.forEach { spec ->
                                SelectChip(
                                    label = spec.label,
                                    selected = model.modelId == spec.id,
                                    onClick = {
                                        scope.launch {
                                            apiRepository.updateModel(model.id, modelId = spec.id)
                                        }
                                    },
                                )
                            }
                        }
                        Text("API 모델 ID: ${model.modelId}", style = MaterialTheme.typography.bodySmall, color = NamiColors.Sub)
                    }
                }
            }

            item(key = "sec_params") { SectionHeader("생성 파라미터") }
            item(key = "params_card") {
                CardPanel {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParamField(
                            label = "최대 컨텍스트",
                            value = maxContextInput,
                            onValueChange = { maxContextInput = it },
                            modifier = Modifier.weight(1f),
                        )
                        ParamField(
                            label = "최대 출력 토큰",
                            value = maxTokensInput,
                            onValueChange = { maxTokensInput = it },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ParamField(
                            label = "Temperature",
                            value = tempInput,
                            placeholder = "비움",
                            onValueChange = { tempInput = it },
                            modifier = Modifier.weight(1f),
                        )
                        ParamField(
                            label = "Top P",
                            value = topPInput,
                            placeholder = "비움",
                            onValueChange = { topPInput = it },
                            modifier = Modifier.weight(1f),
                        )
                        ParamField(
                            label = "Top K",
                            value = topKInput,
                            placeholder = "비움",
                            onValueChange = { topKInput = it },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                apiRepository.updateModel(
                                    id = model.id,
                                    maxContext = maxContextInput.trim().toIntOrNull(),
                                    maxTokens = maxTokensInput.trim().toIntOrNull(),
                                    temperature = tempInput.trim().toDoubleOrNull(),
                                    clearTemperature = tempInput.isBlank(),
                                    topP = topPInput.trim().toDoubleOrNull(),
                                    clearTopP = topPInput.isBlank(),
                                    topK = topKInput.trim().toIntOrNull(),
                                    clearTopK = topKInput.isBlank(),
                                )
                                testResult = ConnectionCheckResult(true, "파라미터를 저장했어요.")
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("파라미터 저장")
                    }
                }
            }

            item(key = "sec_thinking") { SectionHeader("추론 · 출력 형식") }
            item(key = "thinking_row") {
                GroupedCardRow(
                    index = 0,
                    total = 1,
                    title = "추론 (Thinking) 사용",
                    subtitle = "모델의 사고 토큰 예산 또는 추론 강도를 설정합니다.",
                    trailing = {
                        NamiSwitch(checked = model.thinkingEnabled) { on ->
                            scope.launch { apiRepository.updateModel(model.id, thinkingEnabled = on) }
                        }
                    },
                )
            }

            item(key = "thinking_detail") {
                AnimatedVisibility(visible = model.thinkingEnabled) {
                    Column(Modifier.padding(top = 8.dp)) {
                        CardPanel {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ParamField(
                                    label = "추론 토큰 예산 (비움 = 자동)",
                                    value = budgetInput,
                                    placeholder = "예: 8192",
                                    onValueChange = { budgetInput = it },
                                    modifier = Modifier.weight(1f),
                                )
                                Button(
                                    onClick = {
                                        scope.launch {
                                            apiRepository.updateModel(
                                                id = model.id,
                                                thinkingBudget = budgetInput.trim().toIntOrNull(),
                                                clearThinkingBudget = budgetInput.isBlank(),
                                            )
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                                ) {
                                    Text("저장")
                                }
                            }
                            Text("추론 강도 (Effort)", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(
                                    null to "미지정",
                                    "minimal" to "minimal",
                                    "low" to "low",
                                    "medium" to "medium",
                                    "high" to "high",
                                    "xhigh" to "xhigh",
                                ).forEach { (value, label) ->
                                    SelectChip(
                                        label = label,
                                        selected = model.thinkingEffort == value,
                                        onClick = {
                                            scope.launch {
                                                apiRepository.updateModel(
                                                    id = model.id,
                                                    thinkingEffort = value,
                                                    clearThinkingEffort = value == null,
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "structured_card") {
                Column(Modifier.padding(top = 8.dp)) {
                    CardPanel {
                        Text("구조화 출력", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("auto" to "auto", "none" to "none").forEach { (key, label) ->
                                SelectChip(
                                    label = label,
                                    selected = model.structuredOutput == key,
                                    onClick = { scope.launch { apiRepository.updateModel(model.id, structuredOutput = key) } },
                                )
                            }
                        }
                    }
                }
            }

            item(key = "sec_test") { SectionHeader("연결 테스트") }
            item(key = "test_card") {
                CardPanel {
                    OutlinedButton(
                        enabled = provider != null && !testing,
                        onClick = {
                            val p = provider ?: return@OutlinedButton
                            testing = true
                            testResult = null
                            scope.launch {
                                testResult = connectionClient.testModel(model, p, testPrompt())
                                testing = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (testing) "요청 보내는 중…" else "모델 응답 테스트 (OK)", color = NamiColors.Ink)
                    }
                    testResult?.let { StatusBanner(it) }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = NamiColors.Card,
            title = { Text("모델 삭제") },
            text = { Text("'${model.name}' 모델을 삭제할까요? 프로세서 배정에서도 해제됩니다.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        scope.launch {
                            apiRepository.removeModel(model.id)
                            onBack()
                        }
                    },
                ) { Text("삭제", color = NamiColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }
}

@Composable
private fun ParamField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = if (placeholder.isNotEmpty()) { { Text(placeholder, color = NamiColors.Sub) } } else null,
        singleLine = true,
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = NamiColors.Line,
            focusedBorderColor = NamiColors.Ink,
        ),
        modifier = modifier,
    )
}
