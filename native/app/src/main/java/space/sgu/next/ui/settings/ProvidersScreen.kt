package space.sgu.next.ui.settings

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Key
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import space.sgu.next.core.platform.PlatformBridge
import space.sgu.next.data.api.ApiCatalog
import space.sgu.next.data.api.ApiConnectionClient
import space.sgu.next.data.api.ApiRepository
import space.sgu.next.data.api.ConnectionCheckResult
import space.sgu.next.data.api.ProviderConfig
import space.sgu.next.data.api.ProviderPreset
import space.sgu.next.ui.components.EmptyPlaceholder
import space.sgu.next.ui.components.GroupedCardRow
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.components.SectionHeader
import space.sgu.next.ui.theme.NamiColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProvidersScreen(
    apiRepository: ApiRepository,
    onOpenProvider: (String) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val state by apiRepository.state.collectAsState()
    val scope = rememberCoroutineScope()

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = "프로바이더",
                subtitle = "Vertex AI · NovelAI API 연결",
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
            item(key = "sec_add") { SectionHeader("프로바이더 추가") }
            item(key = "add_vertex") {
                GroupedCardRow(
                    index = 0,
                    total = 2,
                    title = "Vertex AI 추가",
                    subtitle = "서비스 계정 JSON 전체 붙여넣기 · Hydrogen / Neon / Argon / Carbon",
                    icon = Icons.Outlined.Add,
                    onClick = {
                        scope.launch {
                            val id = apiRepository.addProvider(ProviderPreset.Vertex)
                            onOpenProvider(id)
                        }
                    },
                )
            }
            item(key = "add_nai") {
                GroupedCardRow(
                    index = 1,
                    total = 2,
                    title = "NovelAI (이미지) 추가",
                    subtitle = "Persistent API Token · V5 Full / V5 Full Medium (V5M)",
                    icon = Icons.Outlined.Image,
                    onClick = {
                        scope.launch {
                            val id = apiRepository.addProvider(ProviderPreset.NovelAiImage)
                            onOpenProvider(id)
                        }
                    },
                )
            }

            item(key = "sec_list") { SectionHeader("등록된 프로바이더 (${state.providers.size}개)") }
            if (state.providers.isEmpty()) {
                item(key = "empty") {
                    EmptyPlaceholder(
                        icon = Icons.Outlined.Key,
                        title = "등록된 프로바이더가 없어요",
                        description = "위에서 Vertex AI 또는 NovelAI를 추가해 API를 연결하세요.",
                    )
                }
            } else {
                state.providers.forEachIndexed { index, provider ->
                    item(key = provider.id) {
                        GroupedCardRow(
                            index = index,
                            total = state.providers.size,
                            title = provider.name,
                            subtitle = providerSubtitle(provider, state.modelsForProvider(provider.id).size),
                            icon = if (provider.isNovelAiImage) Icons.Outlined.Image else Icons.Outlined.Key,
                            onClick = { onOpenProvider(provider.id) },
                        )
                    }
                }
            }
        }
    }
}

private fun providerSubtitle(provider: ProviderConfig, modelCount: Int): String = buildString {
    append(
        when {
            provider.isVertex -> "Vertex AI (${provider.vertexLocation})"
            provider.isNovelAiImage -> "NovelAI 이미지"
            else -> provider.format.ifBlank { "프로바이더" }
        },
    )
    append(" · ")
    append(if (provider.hasCredential) "인증 저장됨" else "인증 필요")
    if (provider.isVertex) {
        append(" · 모델 ${modelCount}개")
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProviderDetailScreen(
    providerId: String,
    apiRepository: ApiRepository,
    connectionClient: ApiConnectionClient,
    onOpenModel: (String) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val state by apiRepository.state.collectAsState()
    val provider = state.provider(providerId)
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    if (provider == null) {
        Scaffold(
            containerColor = NamiColors.Bg,
            topBar = { NamiTopBar(title = "프로바이더", onBack = onBack) },
        ) { pad ->
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
                Text("프로바이더를 찾을 수 없어요.", color = NamiColors.Sub)
            }
        }
        return
    }

    var nameInput by remember(provider.id, provider.name) { mutableStateOf(provider.name) }
    var saJsonInput by remember(provider.id) { mutableStateOf("") }
    var apiKeyInput by remember(provider.id) { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var statusResult by remember { mutableStateOf<ConnectionCheckResult?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val myModels = state.modelsForProvider(provider.id)

    fun runConnectionCheck() {
        val current = apiRepository.state.value.provider(providerId) ?: return
        checking = true
        statusResult = null
        scope.launch {
            statusResult = connectionClient.testProviderConnection(current)
            checking = false
        }
    }

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = provider.name,
                subtitle = if (provider.isVertex) "Vertex AI (서비스 계정 JSON)" else if (provider.isNovelAiImage) "NovelAI 이미지 API" else provider.format,
                onBack = onBack,
                actions = {
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Outlined.Delete, contentDescription = "프로바이더 삭제", tint = NamiColors.Danger)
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
            item(key = "name_card") {
                CardPanel {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = nameInput,
                            onValueChange = { nameInput = it },
                            label = { Text("프로바이더 이름") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = NamiColors.Line,
                                focusedBorderColor = NamiColors.Ink,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            enabled = nameInput.trim().isNotEmpty() && nameInput.trim() != provider.name,
                            onClick = { scope.launch { apiRepository.renameProvider(provider.id, nameInput) } },
                            colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                        ) {
                            Text("저장")
                        }
                    }
                }
            }

            if (provider.isVertex) {
                item(key = "sec_vertex_auth") { SectionHeader("Vertex AI 서비스 계정 JSON") }
                item(key = "vertex_auth_card") {
                    CardPanel {
                        if (provider.hasCredential) {
                            Text(
                                text = "인증 저장됨",
                                style = MaterialTheme.typography.labelLarge,
                                color = NamiColors.Accent,
                            )
                            Text(
                                text = "Project: ${provider.vertexProjectId}\nEmail: ${provider.vertexClientEmail}",
                                style = MaterialTheme.typography.bodySmall,
                                color = NamiColors.Sub,
                            )
                        } else {
                            Text(
                                text = "Google Cloud 서비스 계정 JSON 전체를 아래에 붙여넣으면 자동으로 파싱해 암호화 저장합니다.",
                                style = MaterialTheme.typography.bodySmall,
                                color = NamiColors.Sub,
                            )
                        }

                        OutlinedTextField(
                            value = saJsonInput,
                            onValueChange = { pasted ->
                                saJsonInput = pasted
                                if (ApiRepository.parseVertexServiceAccountJson(pasted) != null) {
                                    scope.launch {
                                        runCatching { apiRepository.setVertexServiceAccountJson(provider.id, pasted) }
                                            .onSuccess {
                                                saJsonInput = ""
                                                statusResult = ConnectionCheckResult(true, "서비스 계정 JSON을 저장했어요. 연결 확인 중…")
                                                runConnectionCheck()
                                            }
                                            .onFailure { t ->
                                                statusResult = ConnectionCheckResult(false, t.message ?: "JSON 저장 실패")
                                            }
                                    }
                                }
                            },
                            label = { Text("서비스 계정 JSON 전체 붙여넣기") },
                            placeholder = { Text("""{ "type": "service_account", "project_id": "...", ... }""", color = NamiColors.Sub) },
                            minLines = 3,
                            maxLines = 6,
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = NamiColors.Line,
                                focusedBorderColor = NamiColors.Ink,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                enabled = saJsonInput.isNotBlank(),
                                onClick = {
                                    scope.launch {
                                        runCatching { apiRepository.setVertexServiceAccountJson(provider.id, saJsonInput) }
                                            .onSuccess {
                                                saJsonInput = ""
                                                runConnectionCheck()
                                            }
                                            .onFailure { t ->
                                                statusResult = ConnectionCheckResult(false, t.message ?: "올바른 서비스 계정 JSON이 아니에요.")
                                            }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                            ) {
                                Text("JSON 저장")
                            }

                            if (PlatformBridge.pickJsonFileToRead != null) {
                                OutlinedButton(
                                    onClick = {
                                        PlatformBridge.pickJsonFileToRead?.invoke("Vertex 서비스 계정 JSON 선택") { raw ->
                                            if (raw.isNullOrBlank()) return@invoke
                                            scope.launch {
                                                runCatching { apiRepository.setVertexServiceAccountJson(provider.id, raw) }
                                                    .onSuccess { runConnectionCheck() }
                                                    .onFailure { t -> statusResult = ConnectionCheckResult(false, t.message ?: "JSON 읽기 실패") }
                                            }
                                        }
                                    },
                                ) {
                                    Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("JSON 파일 열기", color = NamiColors.Ink)
                                }
                            }

                            OutlinedButton(
                                enabled = provider.hasCredential && !checking,
                                onClick = { runConnectionCheck() },
                            ) {
                                Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (checking) "확인 중…" else "연결 확인", color = NamiColors.Ink)
                            }

                            if (provider.hasCredential) {
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            val json = apiRepository.buildVertexServiceAccountJson(provider.id)
                                            if (json != null) {
                                                clipboard.setText(AnnotatedString(json))
                                                statusResult = ConnectionCheckResult(true, "서비스 계정 JSON을 클립보드에 복사했어요.")
                                            }
                                        }
                                    },
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("JSON 복사", color = NamiColors.Ink)
                                }

                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            apiRepository.removeApiKey(provider.id)
                                            statusResult = ConnectionCheckResult(true, "저장된 서비스 계정 인증을 삭제했어요.")
                                        }
                                    },
                                ) {
                                    Text("인증 삭제", color = NamiColors.Danger)
                                }
                            }
                        }

                        statusResult?.let { StatusBanner(it) }

                        Spacer(Modifier.height(4.dp))
                        Text("리전 (Location)", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ApiCatalog.vertexLocations.forEach { loc ->
                                SelectChip(
                                    label = loc,
                                    selected = provider.vertexLocation == loc,
                                    onClick = { scope.launch { apiRepository.updateVertexLocation(provider.id, loc) } },
                                )
                            }
                        }
                    }
                }

                item(key = "sec_vertex_flags") { SectionHeader("부가기능 (이 프로바이더 전체 모델 적용)") }
                item(key = "flag_stream") {
                    GroupedCardRow(
                        index = 0,
                        total = 4,
                        title = "스트리밍",
                        subtitle = "응답 텍스트를 생성되는 대로 실시간으로 표시합니다.",
                        trailing = {
                            NamiSwitch(checked = provider.stream) { on ->
                                scope.launch { apiRepository.updateProviderFlags(provider.id, stream = on) }
                            }
                        },
                    )
                }
                item(key = "flag_stream_once") {
                    GroupedCardRow(
                        index = 1,
                        total = 4,
                        title = "한 번에 받기",
                        subtitle = "서버에서는 스트리밍으로 받되, 화면에는 완료 후 한 번에 표시합니다.",
                        trailing = {
                            NamiSwitch(checked = provider.streamAtOnce) { on ->
                                scope.launch { apiRepository.updateProviderFlags(provider.id, streamAtOnce = on) }
                            }
                        },
                    )
                }
                item(key = "flag_first_sys") {
                    GroupedCardRow(
                        index = 2,
                        total = 4,
                        title = "First System Prompt",
                        subtitle = "맨 앞 시스템 메시지만 시스템 지시로 보내고, 중간 시스템 메시지는 user로 변환합니다.",
                        trailing = {
                            NamiSwitch(checked = provider.firstSystem) { on ->
                                scope.launch { apiRepository.updateProviderFlags(provider.id, firstSystem = on) }
                            }
                        },
                    )
                }
                item(key = "flag_alt_role") {
                    GroupedCardRow(
                        index = 3,
                        total = 4,
                        title = "Alternate Role",
                        subtitle = "같은 역할의 메시지가 연속으로 오면 하나의 메시지로 합칩니다.",
                        trailing = {
                            NamiSwitch(checked = provider.altRole) { on ->
                                scope.launch { apiRepository.updateProviderFlags(provider.id, altRole = on) }
                            }
                        },
                    )
                }

                item(key = "sec_vertex_models") { SectionHeader("Vertex 모델 선택 (4종)") }
                item(key = "vertex_model_picker") {
                    CardPanel {
                        Text(
                            text = "사용할 모델을 눌러 등록하세요. 이미 등록된 모델을 누르면 세부 설정으로 이동합니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = NamiColors.Sub,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ApiCatalog.vertexModels.forEach { spec ->
                                val registered = myModels.firstOrNull { it.modelId == spec.id }
                                SelectChip(
                                    label = if (registered != null) "${spec.label} ✓" else "+ ${spec.label}",
                                    selected = registered != null,
                                    onClick = {
                                        if (registered != null) {
                                            onOpenModel(registered.id)
                                        } else {
                                            scope.launch {
                                                apiRepository.addModel(provider.id, spec.id, spec.label)
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                if (myModels.isNotEmpty()) {
                    item(key = "sec_registered_models") { SectionHeader("등록된 모델 (${myModels.size}개)") }
                    myModels.forEachIndexed { idx, model ->
                        item(key = "m_${model.id}") {
                            GroupedCardRow(
                                index = idx,
                                total = myModels.size,
                                title = model.name,
                                subtitle = model.modelId,
                                icon = Icons.Outlined.Memory,
                                onClick = { onOpenModel(model.id) },
                            )
                        }
                    }
                }
            } else if (provider.isNovelAiImage) {
                item(key = "sec_nai_auth") { SectionHeader("NovelAI API 키") }
                item(key = "nai_auth_card") {
                    CardPanel {
                        val hintText = if (provider.hasCredential) {
                            "저장됨 (끝자리 ····${provider.keyHint.orEmpty()})"
                        } else {
                            "NovelAI Persistent API Token (pst-…)을 입력하세요."
                        }
                        Text(hintText, style = MaterialTheme.typography.bodySmall, color = NamiColors.Sub)

                        OutlinedTextField(
                            value = apiKeyInput,
                            onValueChange = { apiKeyInput = it },
                            label = { Text("Persistent API Token") },
                            placeholder = { Text("pst-...", color = NamiColors.Sub) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = NamiColors.Line,
                                focusedBorderColor = NamiColors.Ink,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                enabled = apiKeyInput.isNotBlank(),
                                onClick = {
                                    scope.launch {
                                        apiRepository.setApiKey(provider.id, apiKeyInput)
                                        apiKeyInput = ""
                                        runConnectionCheck()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                            ) {
                                Text("키 저장")
                            }

                            OutlinedButton(
                                enabled = provider.hasCredential && !checking,
                                onClick = { runConnectionCheck() },
                            ) {
                                Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (checking) "확인 중…" else "연결 확인", color = NamiColors.Ink)
                            }

                            if (provider.hasCredential) {
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            val k = apiRepository.getApiKey(provider.id)
                                            if (!k.isNullOrEmpty()) {
                                                clipboard.setText(AnnotatedString(k))
                                                statusResult = ConnectionCheckResult(true, "API 키를 클립보드에 복사했어요.")
                                            }
                                        }
                                    },
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("키 복사", color = NamiColors.Ink)
                                }

                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            apiRepository.removeApiKey(provider.id)
                                            statusResult = ConnectionCheckResult(true, "저장된 API 키를 삭제했어요.")
                                        }
                                    },
                                ) {
                                    Text("키 삭제", color = NamiColors.Danger)
                                }
                            }
                        }

                        statusResult?.let { StatusBanner(it) }
                    }
                }

                item(key = "sec_nai_models") { SectionHeader("지원 이미지 모델 (2종)") }
                ApiCatalog.novelAiImageModels.forEachIndexed { idx, spec ->
                    item(key = "nai_${spec.id}") {
                        GroupedCardRow(
                            index = idx,
                            total = ApiCatalog.novelAiImageModels.size,
                            title = spec.label,
                            subtitle = spec.id,
                            icon = Icons.Outlined.Image,
                            trailing = {
                                Icon(Icons.Outlined.Check, contentDescription = null, tint = NamiColors.Accent, modifier = Modifier.size(18.dp))
                            },
                        )
                    }
                }
            } else {
                item(key = "legacy_provider_info") {
                    CardPanel {
                        Text(
                            text = "기존 설정에서 불러온 프로바이더(${provider.format})입니다. 데이터는 손실 없이 보존됩니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = NamiColors.Sub,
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
            title = { Text("프로바이더 삭제") },
            text = { Text("'${provider.name}'와 연결된 모델이 함께 삭제되며, 프로세서 배정에서도 해제됩니다.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        scope.launch {
                            apiRepository.removeProvider(provider.id)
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
internal fun CardPanel(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(shape)
            .background(NamiColors.Card)
            .border(1.dp, NamiColors.Line, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        content()
    }
}

@Composable
internal fun SelectChip(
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
internal fun NamiSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = NamiColors.Ink,
        ),
    )
}

@Composable
internal fun StatusBanner(result: ConnectionCheckResult) {
    val suffix = if (result.elapsedMs > 0L) " · ${result.elapsedMs}ms" else ""
    Text(
        text = result.message + suffix,
        style = MaterialTheme.typography.bodySmall,
        color = if (result.ok) NamiColors.Ink else NamiColors.Danger,
    )
}
