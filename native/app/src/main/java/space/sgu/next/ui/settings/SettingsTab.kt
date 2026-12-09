package space.sgu.next.ui.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import space.sgu.next.BuildConfig
import space.sgu.next.core.platform.PlatformBridge
import space.sgu.next.core.storage.SecretVault
import space.sgu.next.data.api.ApiRepository
import space.sgu.next.data.background.BackgroundWorkRepository
import space.sgu.next.data.character.CharacterRepository
import space.sgu.next.data.drive.GoogleDriveService
import space.sgu.next.data.reference.ReferenceRepository
import space.sgu.next.data.settings.SettingsRepository
import space.sgu.next.ui.components.GroupedCardRow
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.components.SectionHeader
import space.sgu.next.ui.theme.NamiColors
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsTab(
    filesDir: File,
    characterRepository: CharacterRepository,
    referenceRepository: ReferenceRepository,
    settingsRepository: SettingsRepository,
    apiRepository: ApiRepository,
    backgroundWorkRepository: BackgroundWorkRepository,
    requestLogRepository: space.sgu.next.data.workshop.RequestLogRepository,
    vertexBillingRepository: space.sgu.next.data.workshop.VertexBillingRepository,
    secretVault: SecretVault,
    googleDriveService: GoogleDriveService,
    onOpenProcessors: () -> Unit,
    onOpenProviders: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenRequestLogs: () -> Unit,
    onOpenVertexCredit: () -> Unit,
    onOpenBackgroundWork: () -> Unit,
    onOpenDriveBackup: () -> Unit,
) {
    val characters by characterRepository.state.collectAsState()
    val references by referenceRepository.state.collectAsState()
    val settings by settingsRepository.summary.collectAsState()
    val api by apiRepository.state.collectAsState()
    val bgSettings by backgroundWorkRepository.settings.collectAsState()
    val activeJobs by backgroundWorkRepository.activeJobs.collectAsState()
    val requestLogs by requestLogRepository.entries.collectAsState()
    val vertexBilling by vertexBillingRepository.state.collectAsState()
    val driveState by googleDriveService.state.collectAsState()
    val secretCount by produceState<Int?>(initialValue = null, key1 = secretVault, key2 = settings) {
        value = secretVault.count()
    }

    val mainModelName = api.model(api.processors.mainModelId)?.name ?: "미지정"
    val providerSummary = if (api.providers.isEmpty()) {
        "없음 · 눌러서 추가 (Vertex AI · NovelAI)"
    } else {
        "${api.providers.size}개 · " + api.providers.joinToString(", ") { it.name }
    }
    val creditSubtitle = buildString {
        append("남은 크레딧 ")
        append(space.sgu.next.data.workshop.VertexPricing.formatUsd(vertexBilling.remainingUsd))
        append(" / ")
        append(space.sgu.next.data.workshop.VertexPricing.formatUsd(vertexBilling.creditBudgetUsd))
        append(" (사용 ")
        append(space.sgu.next.data.workshop.VertexPricing.formatUsd(vertexBilling.usedUsd))
        append(" · ")
        append("${vertexBilling.requestCount}회)")
    }

    val bgSubtitle = buildString {
        append(if (bgSettings.foregroundService) "포그라운드 서비스 켜짐" else "포그라운드 서비스 꺼짐")
        if (PlatformBridge.isDesktop) {
            val hk = PlatformBridge.hideHotkeyLabel?.invoke()
            if (!hk.isNullOrBlank()) append(" · 숨기기 $hk")
        }
        if (activeJobs.isNotEmpty()) {
            append(" · 진행 중 ${activeJobs.size}개")
        }
    }

    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(rememberTopAppBarState())

    Scaffold(
        containerColor = NamiColors.Bg,
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            NamiTopBar(
                title = "설정",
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
            item(key = "sec_exec") { SectionHeader("실행 · API") }
            item(key = "row_processors") {
                GroupedCardRow(
                    index = 0,
                    total = 5,
                    title = "프로세서 배정",
                    subtitle = "메인 $mainModelName",
                    icon = Icons.Outlined.Tune,
                    onClick = onOpenProcessors,
                )
            }
            item(key = "row_providers") {
                GroupedCardRow(
                    index = 1,
                    total = 5,
                    title = "프로바이더",
                    subtitle = providerSummary,
                    icon = Icons.Outlined.Key,
                    onClick = onOpenProviders,
                )
            }
            item(key = "row_models") {
                GroupedCardRow(
                    index = 2,
                    total = 5,
                    title = "모델",
                    subtitle = "등록된 모델 ${api.models.size}개",
                    icon = Icons.Outlined.Memory,
                    onClick = onOpenModels,
                )
            }
            item(key = "row_vertex_credit") {
                GroupedCardRow(
                    index = 3,
                    total = 5,
                    title = "Vertex AI 크레딧",
                    subtitle = creditSubtitle,
                    icon = Icons.Outlined.Cloud,
                    onClick = onOpenVertexCredit,
                )
            }
            item(key = "row_request_logs") {
                GroupedCardRow(
                    index = 4,
                    total = 5,
                    title = "요청 기록",
                    subtitle = "최근 AI 요청 전체 · 응답 로그 (${requestLogs.size}건)",
                    icon = Icons.Outlined.CollectionsBookmark,
                    onClick = onOpenRequestLogs,
                )
            }

            item(key = "sec_backup") { SectionHeader("백그라운드 · 연동") }
            item(key = "row_background") {
                GroupedCardRow(
                    index = 0,
                    total = 2,
                    title = "백그라운드 작업",
                    subtitle = bgSubtitle,
                    icon = Icons.Outlined.Notifications,
                    onClick = onOpenBackgroundWork,
                )
            }
            item(key = "row_drive") {
                val subtitle = if (driveState.connected) {
                    "${driveState.accountEmail.ifBlank { "연결됨" }} · 폴더 '${driveState.folderName}'"
                } else {
                    "구글 드라이브 연동 · 백업 덮어쓰기 · 불러오기"
                }
                GroupedCardRow(
                    index = 1,
                    total = 2,
                    title = "구글 드라이브 · 백업 · 복원",
                    subtitle = subtitle,
                    icon = if (driveState.connected) Icons.Outlined.CloudDone else Icons.Outlined.Cloud,
                    onClick = onOpenDriveBackup,
                )
            }

            item(key = "sec_data") { SectionHeader("저장된 데이터 현황") }
            item(key = "row_chars") {
                GroupedCardRow(
                    index = 0,
                    total = 3,
                    title = "캐릭터",
                    subtitle = "${characters.items.size}개 · 폴더 ${characters.folders.size}개",
                    icon = Icons.Outlined.Folder,
                )
            }
            item(key = "row_refs") {
                GroupedCardRow(
                    index = 1,
                    total = 3,
                    title = "참고자료",
                    subtitle = "${references.items.size}개 · 폴더 ${references.folders.size}개",
                    icon = Icons.Outlined.CollectionsBookmark,
                )
            }
            item(key = "row_secrets") {
                GroupedCardRow(
                    index = 2,
                    total = 3,
                    title = "API 키 보관함",
                    subtitle = secretCount?.let { "암호화된 키 ${it}개 (기존 키스토어 호환)" } ?: "불러오는 중",
                    icon = Icons.Outlined.Key,
                )
            }

            item(key = "sec_app") { SectionHeader("앱 정보") }
            item(key = "row_path") {
                GroupedCardRow(
                    index = 0,
                    total = 2,
                    title = "데이터 경로",
                    subtitle = filesDir.absolutePath,
                    icon = Icons.Outlined.Folder,
                )
            }
            item(key = "row_safety") {
                GroupedCardRow(
                    index = 1,
                    total = 2,
                    title = "데이터 보호 모드",
                    subtitle = "기존 파일의 알 수 없는 필드를 보존하고, 원자적 저장을 사용합니다.",
                    icon = Icons.Outlined.Shield,
                )
            }

            item(key = "version_footer") {
                Text(
                    text = "Nami next ${BuildConfig.VERSION_NAME} (빌드 ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodySmall,
                    color = NamiColors.Sub,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                )
            }
        }
    }
}
