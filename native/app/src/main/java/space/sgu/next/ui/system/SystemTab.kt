package space.sgu.next.ui.system

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import space.sgu.next.data.api.ApiCatalog
import space.sgu.next.data.preset.BuiltinPromptsRepository
import space.sgu.next.data.preset.PromptPresetRepository
import space.sgu.next.data.reference.ReferenceRepository
import space.sgu.next.data.style.ArtStyleRepository
import space.sgu.next.ui.components.GroupedCardRow
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.components.SectionHeader
import space.sgu.next.ui.theme.NamiColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SystemTab(
    promptPresetRepository: PromptPresetRepository,
    builtinPromptsRepository: BuiltinPromptsRepository,
    artStyleRepository: ArtStyleRepository,
    referenceRepository: ReferenceRepository,
    onOpenPromptPresets: () -> Unit,
    onOpenBuiltinPrompts: () -> Unit,
    onOpenRisuPresetEditor: () -> Unit,
    onOpenArtStyle: () -> Unit,
    onOpenCharBlockDefaults: () -> Unit,
    onOpenReferences: () -> Unit,
) {
    val presetState by promptPresetRepository.state.collectAsState()
    val builtinState by builtinPromptsRepository.state.collectAsState()
    val currentStyle by artStyleRepository.currentStyle.collectAsState()
    val styleLibrary by artStyleRepository.library.collectAsState()
    val refs by referenceRepository.state.collectAsState()

    val activePresetName = presetState.activePreset?.name ?: "기본"
    val presetSubtitle = "${presetState.presets.size}개 프리셋 · 기본: $activePresetName"

    val modifiedBuiltins = builtinState.overriddenCount
    val builtinSubtitle = "앱 기본 출력 형식 · 요약 · 이미지 규칙 문구" +
        if (modifiedBuiltins > 0) " · ${modifiedBuiltins}개 수정됨" else ""

    val modelLabel = ApiCatalog.novelAiImageModels.firstOrNull { it.id == currentStyle.model }?.label
        ?: currentStyle.model
    val styleSubtitle = "$modelLabel · 저장된 그림체 ${styleLibrary.presets.size}개"

    val refSubtitle = buildString {
        append("${refs.items.size}개 · 폴더 ${refs.folders.size}개")
        if (refs.duplicates.hasDuplicates) {
            append(" · 중복 ${refs.duplicates.total}개 감지됨")
        }
    }

    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(rememberTopAppBarState())

    Scaffold(
        containerColor = NamiColors.Bg,
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            NamiTopBar(
                title = "시스템",
                subtitle = "앱 공용 데이터 및 처리 설정",
                scrollBehavior = scrollBehavior,
            )
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = pad.calculateTopPadding()),
            contentPadding = PaddingValues(bottom = 40.dp),
        ) {
            item(key = "sec_prompt") { SectionHeader("프롬프트 · 프리셋") }
            item(key = "row_prompt_presets") {
                GroupedCardRow(
                    index = 0,
                    total = 3,
                    title = "프롬프트 프리셋",
                    subtitle = presetSubtitle,
                    icon = Icons.Outlined.SmartToy,
                    onClick = onOpenPromptPresets,
                )
            }
            item(key = "row_builtin_prompts") {
                GroupedCardRow(
                    index = 1,
                    total = 3,
                    title = "내장 프롬프트",
                    subtitle = builtinSubtitle,
                    icon = Icons.Outlined.Description,
                    onClick = onOpenBuiltinPrompts,
                )
            }
            item(key = "row_risu_editor") {
                GroupedCardRow(
                    index = 2,
                    total = 3,
                    title = "RisuAI 프리셋 편집기",
                    subtitle = ".risup · .risupreset · .json 열기 · 블록 편집 · 저장",
                    icon = Icons.Outlined.EditNote,
                    onClick = onOpenRisuPresetEditor,
                )
            }

            item(key = "sec_system") { SectionHeader("공용 자산 · 그림체") }
            item(key = "row_style") {
                GroupedCardRow(
                    index = 0,
                    total = 3,
                    title = "그림체 설정",
                    subtitle = styleSubtitle,
                    icon = Icons.Outlined.Palette,
                    onClick = onOpenArtStyle,
                )
            }
            item(key = "row_char_block_defaults") {
                GroupedCardRow(
                    index = 1,
                    total = 3,
                    title = "캐릭터 기본 블럭 세팅",
                    subtitle = "성별 기본 태그블록 양식 수정 · 프리셋 자동 적용",
                    icon = Icons.Outlined.EditNote,
                    onClick = onOpenCharBlockDefaults,
                )
            }
            item(key = "row_refs") {
                GroupedCardRow(
                    index = 2,
                    total = 3,
                    title = "참고자료",
                    subtitle = refSubtitle,
                    icon = Icons.Outlined.CollectionsBookmark,
                    onClick = onOpenReferences,
                )
            }
        }
    }
}
