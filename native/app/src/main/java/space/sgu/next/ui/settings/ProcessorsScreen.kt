package space.sgu.next.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import space.sgu.next.data.api.ApiRepository
import space.sgu.next.ui.components.GroupedCardRow
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.components.SectionHeader
import space.sgu.next.ui.theme.NamiColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProcessorsScreen(
    apiRepository: ApiRepository,
    onOpenProviders: () -> Unit,
    onOpenModels: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val state by apiRepository.state.collectAsState()
    val procs = state.processors
    val chatModels = state.chatModels()
    val scope = rememberCoroutineScope()

    var pickingTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var chatRangeInput by remember(procs.subChatRange) { mutableStateOf(procs.subChatRange.toString()) }
    var timeoutInput by remember(procs.requestTimeoutMs) { mutableStateOf((procs.requestTimeoutMs / 1000L).toString()) }
    var retriesInput by remember(procs.retries) { mutableStateOf(procs.retries.toString()) }
    var savedMsg by remember { mutableStateOf<String?>(null) }

    fun modelLabel(id: String?): String {
        val m = state.model(id) ?: return "미지정"
        val pName = state.provider(m.providerId)?.name ?: "프로바이더"
        return "${m.name} · $pName"
    }

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = "프로세서 배정",
                subtitle = "메인: 작성 · 서브: 판단",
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
            item(key = "sec_main") { SectionHeader("메인 프로세서") }
            item(key = "main_model") {
                GroupedCardRow(
                    index = 0,
                    total = 2,
                    title = "메인 모델 (기본값)",
                    subtitle = modelLabel(procs.mainModelId),
                    icon = Icons.Outlined.Memory,
                    onClick = { pickingTarget = "main" to "modelId" },
                )
            }
            item(key = "main_fallback") {
                GroupedCardRow(
                    index = 1,
                    total = 2,
                    title = "폴백 모델 (선택)",
                    subtitle = "${modelLabel(procs.mainFallbackModelId)} · 메인 실패 시 자동 재시도",
                    icon = Icons.Outlined.Memory,
                    onClick = { pickingTarget = "main" to "fallbackModelId" },
                )
            }

            item(key = "sec_sub") { SectionHeader("서브 프로세서") }
            item(key = "sub_toggle") {
                val totalSubRows = if (procs.subDisabled) 1 else 3
                GroupedCardRow(
                    index = 0,
                    total = totalSubRows,
                    title = "서브 프로세서 비활성화",
                    subtitle = "서브 판단 단계를 건너뛰고 메인 프로세서가 바로 작업합니다.",
                    trailing = {
                        NamiSwitch(checked = procs.subDisabled) { off ->
                            scope.launch { apiRepository.setProcessorField("sub", "disabled", JsonPrimitive(off)) }
                        }
                    },
                )
            }

            if (!procs.subDisabled) {
                item(key = "sub_model") {
                    GroupedCardRow(
                        index = 1,
                        total = 3,
                        title = "서브 모델",
                        subtitle = modelLabel(procs.subModelId),
                        icon = Icons.Outlined.Memory,
                        onClick = { pickingTarget = "sub" to "modelId" },
                    )
                }
                item(key = "sub_fallback") {
                    GroupedCardRow(
                        index = 2,
                        total = 3,
                        title = "서브 폴백 모델 (선택)",
                        subtitle = "${modelLabel(procs.subFallbackModelId)} · 서브 실패 시 자동 재시도",
                        icon = Icons.Outlined.Memory,
                        onClick = { pickingTarget = "sub" to "fallbackModelId" },
                    )
                }
                item(key = "sub_range") {
                    Column(Modifier.padding(top = 8.dp)) {
                        CardPanel {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = chatRangeInput,
                                    onValueChange = { chatRangeInput = it },
                                    label = { Text("채팅 열람 범위 (최근 메시지 수)") },
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        unfocusedBorderColor = NamiColors.Line,
                                        focusedBorderColor = NamiColors.Ink,
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                                Button(
                                    onClick = {
                                        val v = chatRangeInput.trim().toIntOrNull()?.coerceAtLeast(0) ?: return@Button
                                        scope.launch {
                                            apiRepository.setProcessorField("sub", "chatRange", JsonPrimitive(v))
                                            savedMsg = "채팅 열람 범위를 저장했어요."
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                                ) { Text("저장") }
                            }
                        }
                    }
                }
            }

            item(key = "sec_network") { SectionHeader("네트워크") }
            item(key = "network_card") {
                CardPanel {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = timeoutInput,
                            onValueChange = { timeoutInput = it },
                            label = { Text("요청 타임아웃 (초)") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = NamiColors.Line,
                                focusedBorderColor = NamiColors.Ink,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = retriesInput,
                            onValueChange = { retriesInput = it },
                            label = { Text("재시도 횟수 (0~5)") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = NamiColors.Line,
                                focusedBorderColor = NamiColors.Ink,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                apiRepository.updateNetwork(
                                    timeoutSec = timeoutInput.trim().toLongOrNull(),
                                    retries = retriesInput.trim().toIntOrNull(),
                                )
                                savedMsg = "네트워크 설정을 저장했어요."
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("네트워크 설정 저장") }

                    if (!savedMsg.isNullOrBlank()) {
                        Text(savedMsg.orEmpty(), style = MaterialTheme.typography.bodySmall, color = NamiColors.Sub)
                    }
                }
            }

            item(key = "shortcuts") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(onClick = onOpenProviders, modifier = Modifier.weight(1f)) {
                        Text("프로바이더 관리", color = NamiColors.Ink)
                    }
                    OutlinedButton(onClick = onOpenModels, modifier = Modifier.weight(1f)) {
                        Text("모델 관리", color = NamiColors.Ink)
                    }
                }
            }
        }
    }

    pickingTarget?.let { (role, key) ->
        val currentId = when (role to key) {
            "main" to "modelId" -> procs.mainModelId
            "main" to "fallbackModelId" -> procs.mainFallbackModelId
            "sub" to "modelId" -> procs.subModelId
            "sub" to "fallbackModelId" -> procs.subFallbackModelId
            else -> null
        }
        val options: List<Pair<String?, String>> =
            listOf(null to "해제 (미지정)") + chatModels.map { it.id to modelLabel(it.id) }

        AlertDialog(
            onDismissRequest = { pickingTarget = null },
            containerColor = NamiColors.Card,
            title = { Text("모델 선택") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (chatModels.isEmpty()) {
                        Text(
                            text = "등록된 채팅 모델이 없어요. 먼저 프로바이더에서 Vertex AI를 연결하고 모델을 추가해 주세요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = NamiColors.Sub,
                        )
                    }
                    options.forEach { (id, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        apiRepository.setProcessorField(
                                            role = role,
                                            key = key,
                                            value = if (id == null) JsonNull else JsonPrimitive(id),
                                        )
                                    }
                                    pickingTarget = null
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = currentId == id, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(label, style = MaterialTheme.typography.bodyMedium, color = NamiColors.Ink)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickingTarget = null }) { Text("닫기", color = NamiColors.Sub) }
            },
        )
    }
}
