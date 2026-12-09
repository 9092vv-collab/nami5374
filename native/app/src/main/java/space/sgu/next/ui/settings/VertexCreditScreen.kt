package space.sgu.next.ui.settings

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import space.sgu.next.data.api.ApiCatalog
import space.sgu.next.data.api.ApiRepository
import space.sgu.next.data.workshop.VertexBillingRepository
import space.sgu.next.data.workshop.VertexPricing
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.components.SectionHeader
import space.sgu.next.ui.theme.NamiColors
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VertexCreditScreen(
    billingRepository: VertexBillingRepository,
    apiRepository: ApiRepository,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val billing by billingRepository.state.collectAsState()
    val api by apiRepository.state.collectAsState()
    val scope = rememberCoroutineScope()

    var budgetInput by remember(billing.creditBudgetUsd) {
        mutableStateOf(String.format(Locale.US, "%.2f", billing.creditBudgetUsd))
    }
    var krwInput by remember(billing.krwPerUsd) {
        mutableStateOf(String.format(Locale.US, "%.0f", billing.krwPerUsd))
    }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var showSyncUsedDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var editingPriceModel by remember { mutableStateOf<Pair<String, String>?>(null) }

    val knownModels: List<Pair<String, String>> = remember(api.models, billing.byModel) {
        val map = linkedMapOf<String, String>()
        api.models.forEach { m ->
            val provider = api.provider(m.providerId)
            if (provider?.isVertex == true) {
                map[m.modelId] = m.name
            }
        }
        ApiCatalog.vertexModels.forEach { item ->
            map.putIfAbsent(item.id, item.label)
        }
        billing.byModel.forEach { (id, u) ->
            map.putIfAbsent(id, u.modelLabel)
        }
        map.entries.map { it.key to it.value }
    }

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = "Vertex AI 크레딧",
                subtitle = "토큰 사용량 · 예상 금액 · 남은 크레딧",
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
            // Remaining credit hero card
            item(key = "sec_summary") { SectionHeader("남은 크레딧 요약") }
            item(key = "summary_card") {
                CardPanel {
                    Text(
                        text = "남은 크레딧",
                        style = MaterialTheme.typography.labelLarge,
                        color = NamiColors.Sub,
                    )
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = VertexPricing.formatUsd(billing.remainingUsd),
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                            color = NamiColors.Ink,
                        )
                        Text(
                            text = "약 ${VertexPricing.formatKrw(billing.remainingUsd, billing.krwPerUsd)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NamiColors.Sub,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }

                    LinearProgressIndicator(
                        progress = { (1f - billing.usedRatio).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp),
                        color = if (billing.usedRatio >= 0.9f) NamiColors.Danger else NamiColors.Accent,
                        trackColor = NamiColors.SurfaceMuted,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "사용 ${VertexPricing.formatUsd(billing.usedUsd)} (${VertexPricing.formatKrw(billing.usedUsd, billing.krwPerUsd)})",
                            style = MaterialTheme.typography.bodySmall,
                            color = NamiColors.Ink,
                        )
                        Text(
                            text = "총 ${VertexPricing.formatUsd(billing.creditBudgetUsd)} · ${String.format(Locale.US, "%.1f%%", billing.usedRatio * 100f)} 사용",
                            style = MaterialTheme.typography.bodySmall,
                            color = NamiColors.Sub,
                        )
                    }

                    HorizontalDivider(color = NamiColors.Line)

                    val totalOutAll = billing.totalOutputTokens + billing.totalThoughtTokens
                    Text(
                        text = buildString {
                            append("누적 요청 ${billing.requestCount}회 · ")
                            append("입력 ${VertexPricing.formatTokens(billing.totalInputTokens)}")
                            if (billing.totalCachedTokens > 0L) {
                                append("(캐시 ${VertexPricing.formatTokens(billing.totalCachedTokens)})")
                            }
                            append(" · 출력 ${VertexPricing.formatTokens(totalOutAll)}")
                            if (billing.totalThoughtTokens > 0L) {
                                append("(사고 ${VertexPricing.formatTokens(billing.totalThoughtTokens)})")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = NamiColors.Sub,
                    )

                    Text(
                        text = "GCP 서비스 계정 API에서는 실제 무료 크레딧 잔액을 직접 조회할 수 없어, 보유 크레딧에서 앱 내 Vertex AI 요청 토큰 비용을 자동 차감해 계산합니다.",
                        style = MaterialTheme.typography.labelSmall,
                        color = NamiColors.Sub,
                    )
                }
            }

            // Budget & KRW settings
            item(key = "sec_budget") { SectionHeader("크레딧 예산 · 보정") }
            item(key = "budget_card") {
                CardPanel {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(300.0 to "$300 (무료 크레딧)", 100.0 to "$100", 50.0 to "$50").forEach { (amt, label) ->
                            SelectChip(
                                label = label,
                                selected = kotlin.math.abs(billing.creditBudgetUsd - amt) < 0.01,
                                onClick = {
                                    budgetInput = String.format(Locale.US, "%.2f", amt)
                                    scope.launch {
                                        billingRepository.setCreditBudget(amt)
                                        statusMsg = "보유 크레딧을 ${VertexPricing.formatUsd(amt)}로 설정했어요."
                                    }
                                },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = budgetInput,
                            onValueChange = { budgetInput = it },
                            label = { Text("보유 크레딧 (USD)") },
                            singleLine = true,
                            colors = creditFieldColors(),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = krwInput,
                            onValueChange = { krwInput = it },
                            label = { Text("환율 (₩/\$)") },
                            singleLine = true,
                            colors = creditFieldColors(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val b = budgetInput.trim().toDoubleOrNull()
                                val r = krwInput.trim().toDoubleOrNull()
                                if (b == null || b < 0.0) {
                                    statusMsg = "올바른 USD 금액을 입력해 주세요."
                                    return@Button
                                }
                                scope.launch {
                                    billingRepository.setCreditBudget(b, r)
                                    statusMsg = "크레딧 설정을 저장했어요."
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("저장")
                        }
                        OutlinedButton(onClick = { showSyncUsedDialog = true }) {
                            Text("사용액 보정", color = NamiColors.Ink)
                        }
                        OutlinedButton(onClick = { showResetDialog = true }) {
                            Text("초기화", color = NamiColors.Danger)
                        }
                    }
                    if (!statusMsg.isNullOrBlank()) {
                        Text(statusMsg.orEmpty(), style = MaterialTheme.typography.bodySmall, color = NamiColors.Accent)
                    }
                }
            }

            // Per-model usage & pricing
            item(key = "sec_models") { SectionHeader("모델별 사용량 · 단가 (1M 토큰당 USD)") }
            item(key = "models_card") {
                CardPanel {
                    knownModels.forEachIndexed { idx, (modelId, label) ->
                        if (idx > 0) HorizontalDivider(color = NamiColors.Line)
                        val usage = billing.byModel[modelId]
                        val price = VertexPricing.resolvePrice(modelId, billing.customPrices)
                        val isCustom = modelId in billing.customPrices
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = if (label != modelId) "$label ($modelId)" else modelId,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = NamiColors.Ink,
                                )
                                Text(
                                    text = buildString {
                                        append("단가: 입력 \$${price.inputPer1M} / 출력 \$${price.outputPer1M}")
                                        if (isCustom) append(" (사용자 지정)")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NamiColors.Sub,
                                )
                                if (usage != null && usage.requests > 0) {
                                    Text(
                                        text = "${usage.requests}회 · 입력 ${VertexPricing.formatTokens(usage.inputTokens)} / 출력 ${VertexPricing.formatTokens(usage.outputTokens + usage.thoughtTokens)} · ${VertexPricing.formatUsd(usage.costUsd)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NamiColors.Accent,
                                    )
                                }
                            }
                            TextButton(onClick = { editingPriceModel = modelId to label }) {
                                Text("단가 수정", color = NamiColors.Sub)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSyncUsedDialog) {
        var usedInput by remember(billing.usedUsd) {
            mutableStateOf(String.format(Locale.US, "%.4f", billing.usedUsd))
        }
        AlertDialog(
            onDismissRequest = { showSyncUsedDialog = false },
            containerColor = NamiColors.Card,
            title = { Text("누적 사용 금액 보정") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "GCP 콘솔에서 확인한 실제 누적 사용액(USD)을 입력하면 남은 크레딧을 맞출 수 있습니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NamiColors.Sub,
                    )
                    OutlinedTextField(
                        value = usedInput,
                        onValueChange = { usedInput = it },
                        label = { Text("누적 사용액 (USD)") },
                        singleLine = true,
                        colors = creditFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val v = usedInput.trim().toDoubleOrNull() ?: return@TextButton
                        showSyncUsedDialog = false
                        scope.launch {
                            billingRepository.setUsedUsdOverride(v)
                            statusMsg = "누적 사용액을 ${VertexPricing.formatUsd(v)}로 맞췄어요."
                        }
                    },
                ) { Text("적용", color = NamiColors.Ink) }
            },
            dismissButton = {
                TextButton(onClick = { showSyncUsedDialog = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            containerColor = NamiColors.Card,
            title = { Text("사용량 초기화") },
            text = { Text("누적 사용 금액과 토큰 기록을 0으로 초기화할까요? (보유 크레딧 설정은 유지됩니다)") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetDialog = false
                        scope.launch {
                            billingRepository.resetUsage()
                            statusMsg = "Vertex AI 사용량 기록을 초기화했어요."
                        }
                    },
                ) { Text("초기화", color = NamiColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }

    editingPriceModel?.let { (modelId, label) ->
        val curPrice = VertexPricing.resolvePrice(modelId, billing.customPrices)
        var inPrice by remember(modelId) { mutableStateOf(curPrice.inputPer1M.toString()) }
        var outPrice by remember(modelId) { mutableStateOf(curPrice.outputPer1M.toString()) }
        AlertDialog(
            onDismissRequest = { editingPriceModel = null },
            containerColor = NamiColors.Card,
            title = { Text("단가 수정 · $label") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "100만(1M) 토큰당 USD 단가를 입력하세요.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NamiColors.Sub,
                    )
                    OutlinedTextField(
                        value = inPrice,
                        onValueChange = { inPrice = it },
                        label = { Text("입력 단가 (USD / 1M)") },
                        singleLine = true,
                        colors = creditFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = outPrice,
                        onValueChange = { outPrice = it },
                        label = { Text("출력 단가 (USD / 1M)") },
                        singleLine = true,
                        colors = creditFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val ip = inPrice.trim().toDoubleOrNull() ?: return@TextButton
                        val op = outPrice.trim().toDoubleOrNull() ?: return@TextButton
                        editingPriceModel = null
                        scope.launch {
                            billingRepository.setCustomPrice(modelId, ip, op)
                            statusMsg = "$label 단가를 저장했어요."
                        }
                    },
                ) { Text("저장", color = NamiColors.Ink) }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (modelId in billing.customPrices) {
                        TextButton(
                            onClick = {
                                editingPriceModel = null
                                scope.launch {
                                    billingRepository.clearCustomPrice(modelId)
                                    statusMsg = "$label 단가를 기본값으로 되돌렸어요."
                                }
                            },
                        ) { Text("기본값", color = NamiColors.Sub) }
                    }
                    TextButton(onClick = { editingPriceModel = null }) { Text("취소", color = NamiColors.Sub) }
                }
            },
        )
    }
}

@Composable
private fun creditFieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedContainerColor = NamiColors.Card,
    focusedContainerColor = NamiColors.Card,
    unfocusedBorderColor = NamiColors.Line,
    focusedBorderColor = NamiColors.Ink,
)
