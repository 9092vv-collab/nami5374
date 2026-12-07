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

    var pickingKey by remember { mutableStateOf<String?>(null) }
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
                subtitle = "메인 프로세서가 판단·열람·작성을 모두 수행합니다",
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
                    onClick = { pickingKey = "modelId" },
                )
            }
            item(key = "main_fallback") {
                GroupedCardRow(
                    index = 1,
                    total = 2,
                    title = "폴백 모델 (선택)",
                    subtitle = "${modelLabel(procs.mainFallbackModelId)} · 메인 실패 시 자동 재시도",
                    icon = Icons.Outlined.Memory,
                    onClick = { pickingKey = "fallbackModelId" },
                )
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

    pickingKey?.let { key ->
        val currentId = if (key == "modelId") procs.mainModelId else procs.mainFallbackModelId
        val options: List<Pair<String?, String>> =
            listOf(null to "해제 (미지정)") + chatModels.map { it.id to modelLabel(it.id) }

        AlertDialog(
            onDismissRequest = { pickingKey = null },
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
                                            role = "main",
                                            key = key,
                                            value = if (id == null) JsonNull else JsonPrimitive(id),
                                        )
                                    }
                                    pickingKey = null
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
                TextButton(onClick = { pickingKey = null }) { Text("닫기", color = NamiColors.Sub) }
            },
        )
    }
}
