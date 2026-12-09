package space.sgu.next.ui.system

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.StarBorder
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
import space.sgu.next.data.api.ApiRepository
import space.sgu.next.data.style.ArtStyleConfig
import space.sgu.next.data.style.ArtStyleRepository
import space.sgu.next.data.style.SavedArtStyle
import space.sgu.next.ui.components.EmptyPlaceholder
import space.sgu.next.ui.components.GroupedCardRow
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.components.SectionHeader
import space.sgu.next.ui.settings.CardPanel
import space.sgu.next.ui.settings.SelectChip
import space.sgu.next.ui.theme.NamiColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ArtStyleScreen(
    artStyleRepository: ArtStyleRepository,
    apiRepository: ApiRepository,
    onOpenProviders: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val current by artStyleRepository.currentStyle.collectAsState()
    val library by artStyleRepository.library.collectAsState()
    val apiState by apiRepository.state.collectAsState()
    val naiProviders = apiState.providers.filter { it.isNovelAiImage }
    val scope = rememberCoroutineScope()

    var providerId by remember(current) { mutableStateOf(current.providerId) }
    var model by remember(current) { mutableStateOf(current.model) }
    var sampler by remember(current) { mutableStateOf(current.sampler) }
    var stepsInput by remember(current) { mutableStateOf(current.steps.toString()) }
    var guidanceInput by remember(current) { mutableStateOf(current.guidance.toString()) }
    var rescaleInput by remember(current) { mutableStateOf(current.rescale.toString()) }
    var promptInput by remember(current) { mutableStateOf(current.prompt) }
    var qualityInput by remember(current) { mutableStateOf(current.quality) }
    var negativeInput by remember(current) { mutableStateOf(current.negative) }

    var statusMsg by remember { mutableStateOf<String?>(null) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var presetNameInput by remember { mutableStateOf("") }
    var pendingSwitchPreset by remember { mutableStateOf<SavedArtStyle?>(null) }
    var deletePresetTarget by remember { mutableStateOf<SavedArtStyle?>(null) }

    fun buildEditedStyle(): ArtStyleConfig = ArtStyleConfig(
        providerId = providerId,
        model = model,
        steps = stepsInput.trim().toIntOrNull()?.coerceIn(1, 50) ?: current.steps,
        guidance = guidanceInput.trim().toDoubleOrNull()?.coerceIn(0.0, 20.0) ?: current.guidance,
        rescale = rescaleInput.trim().toDoubleOrNull()?.coerceIn(0.0, 1.0) ?: current.rescale,
        sampler = sampler,
        prompt = promptInput,
        negative = negativeInput,
        quality = qualityInput,
    )

    val isV5M = model == ArtStyleConfig.MODEL_V5_MEDIUM

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = "그림체 설정",
                subtitle = "앱 전체 공용 NovelAI 그림체 · V5 Full / V5M",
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
            item(key = "sec_provider") { SectionHeader("NovelAI 프로바이더 · 모델") }
            item(key = "provider_card") {
                CardPanel {
                    if (naiProviders.isEmpty()) {
                        Text(
                            text = "등록된 NovelAI 프로바이더가 없어요. 설정 → 프로바이더에서 NovelAI를 추가하세요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = NamiColors.Sub,
                        )
                        OutlinedButton(onClick = onOpenProviders) {
                            Text("프로바이더 설정 열기", color = NamiColors.Ink)
                        }
                    } else {
                        Text("프로바이더", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            naiProviders.forEach { p ->
                                SelectChip(
                                    label = p.name,
                                    selected = providerId == p.id || (providerId == null && p == naiProviders.first()),
                                    onClick = { providerId = p.id },
                                )
                            }
                        }
                    }

                    Text("이미지 모델 (2종)", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ApiCatalog.novelAiImageModels.forEach { spec ->
                            SelectChip(
                                label = spec.label,
                                selected = model == spec.id,
                                onClick = { model = spec.id },
                            )
                        }
                    }

                    Text("샘플러", style = MaterialTheme.typography.labelLarge, color = NamiColors.Sub)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ArtStyleConfig.samplers.forEach { (id, label) ->
                            SelectChip(
                                label = label,
                                selected = sampler == id,
                                onClick = { sampler = id },
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = stepsInput,
                            onValueChange = { stepsInput = it },
                            label = { Text("Steps") },
                            singleLine = true,
                            colors = styleFieldColors(),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = guidanceInput,
                            onValueChange = { guidanceInput = it },
                            label = { Text("Guidance") },
                            singleLine = true,
                            colors = styleFieldColors(),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = rescaleInput,
                            onValueChange = { rescaleInput = it },
                            label = { Text("Rescale") },
                            singleLine = true,
                            colors = styleFieldColors(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            item(key = "sec_prompts") { SectionHeader("그림체 프롬프트") }
            item(key = "prompts_card") {
                CardPanel {
                    OutlinedTextField(
                        value = promptInput,
                        onValueChange = { promptInput = it },
                        label = { Text("그림체 프롬프트 (Art Style Prompt)") },
                        minLines = 3,
                        colors = styleFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = qualityInput,
                        onValueChange = { qualityInput = it },
                        label = { Text("퀄리티 태그 (Quality Tags)") },
                        minLines = 2,
                        colors = styleFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = negativeInput,
                        onValueChange = { negativeInput = it },
                        label = { Text("네거티브 프롬프트 (UC)") },
                        minLines = 3,
                        enabled = !isV5M,
                        colors = styleFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (isV5M) {
                        Text(
                            text = "V5 Full Medium (V5M) 모델은 서버에서 네거티브 프롬프트를 무시하므로 전송되지 않습니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = NamiColors.Sub,
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val next = buildEditedStyle()
                                scope.launch {
                                    artStyleRepository.saveCurrentStyle(next)
                                    statusMsg = "현재 그림체 설정을 저장했어요."
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("설정 저장")
                        }
                        OutlinedButton(
                            onClick = {
                                presetNameInput = ""
                                showSavePresetDialog = true
                            },
                        ) {
                            Icon(Icons.Outlined.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("프리셋으로 저장", color = NamiColors.Ink)
                        }
                    }

                    if (!statusMsg.isNullOrBlank()) {
                        Text(statusMsg.orEmpty(), style = MaterialTheme.typography.bodySmall, color = NamiColors.Sub)
                    }
                }
            }

            item(key = "sec_saved") { SectionHeader("저장된 그림체 프리셋 (${library.presets.size}개)") }
            if (library.presets.isEmpty()) {
                item(key = "empty_presets") {
                    EmptyPlaceholder(
                        icon = Icons.Outlined.Palette,
                        title = "저장된 그림체가 없어요",
                        description = "위에서 그림체 설정을 입력한 뒤 '프리셋으로 저장'을 누르면 여기에 보관됩니다.",
                    )
                }
            } else {
                library.presets.forEachIndexed { idx, preset ->
                    item(key = preset.id) {
                        val modelName = ApiCatalog.novelAiImageModels.firstOrNull { it.id == preset.style.model }?.label
                            ?: preset.style.model
                        GroupedCardRow(
                            index = idx,
                            total = library.presets.size,
                            title = preset.name,
                            subtitle = "$modelName · Steps ${preset.style.steps} · ${ArtStyleConfig.samplerLabel(preset.style.sampler)}",
                            icon = Icons.Outlined.Palette,
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { scope.launch { artStyleRepository.toggleFavorite(preset.id) } },
                                    ) {
                                        Icon(
                                            imageVector = if (preset.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                            contentDescription = "즐겨찾기",
                                            tint = if (preset.favorite) NamiColors.Accent else NamiColors.Sub,
                                        )
                                    }
                                    IconButton(onClick = { deletePresetTarget = preset }) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "삭제", tint = NamiColors.Sub)
                                    }
                                }
                            },
                            onClick = {
                                val edited = buildEditedStyle()
                                val hasCustomContent = edited.prompt.isNotBlank() || edited.negative.isNotBlank() || edited.quality.isNotBlank()
                                val alreadySaved = library.presets.any { it.style == edited }
                                if (hasCustomContent && !alreadySaved) {
                                    pendingSwitchPreset = preset
                                } else {
                                    scope.launch {
                                        artStyleRepository.applyPreset(preset.id)
                                        statusMsg = "'${preset.name}' 그림체를 불러왔어요."
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    pendingSwitchPreset?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingSwitchPreset = null },
            containerColor = NamiColors.Card,
            title = { Text("저장되지 않은 그림체 변경사항") },
            text = {
                Text(
                    text = "현재 그림체가 프리셋에 저장돼 있지 않아요. '${target.name}'을(를) 바로 불러오면 현재 그림체 설정이 덮어씌워집니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NamiColors.Ink,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingSwitchPreset = null
                        presetNameInput = ""
                        showSavePresetDialog = true
                    },
                ) { Text("먼저 프리셋으로 저장", color = NamiColors.Accent) }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            pendingSwitchPreset = null
                            scope.launch {
                                artStyleRepository.applyPreset(target.id)
                                statusMsg = "'${target.name}' 그림체를 불러왔어요."
                            }
                        },
                    ) { Text("덮어쓰고 불러오기", color = NamiColors.Danger) }
                    TextButton(onClick = { pendingSwitchPreset = null }) { Text("취소", color = NamiColors.Sub) }
                }
            },
        )
    }

    if (showSavePresetDialog) {
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            containerColor = NamiColors.Card,
            title = { Text("그림체 프리셋 저장") },
            text = {
                OutlinedTextField(
                    value = presetNameInput,
                    onValueChange = { presetNameInput = it },
                    placeholder = { Text("그림체 이름 (같은 이름이면 덮어씀)", color = NamiColors.Sub) },
                    singleLine = true,
                    colors = styleFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = presetNameInput.isNotBlank(),
                    onClick = {
                        val name = presetNameInput.trim()
                        val style = buildEditedStyle()
                        showSavePresetDialog = false
                        scope.launch {
                            artStyleRepository.saveCurrentStyle(style)
                            artStyleRepository.savePresetAs(name, style)
                            statusMsg = "'$name' 프리셋으로 저장했어요."
                        }
                    },
                ) { Text("저장", color = NamiColors.Ink) }
            },
            dismissButton = {
                TextButton(onClick = { showSavePresetDialog = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }

    deletePresetTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deletePresetTarget = null },
            containerColor = NamiColors.Card,
            title = { Text("그림체 삭제") },
            text = { Text("'${target.name}' 그림체 프리셋을 삭제할까요?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deletePresetTarget = null
                        scope.launch { artStyleRepository.deletePreset(target.id) }
                    },
                ) { Text("삭제", color = NamiColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { deletePresetTarget = null }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }
}

@Composable
private fun styleFieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedContainerColor = NamiColors.Card,
    focusedContainerColor = NamiColors.Card,
    unfocusedBorderColor = NamiColors.Line,
    focusedBorderColor = NamiColors.Ink,
)
