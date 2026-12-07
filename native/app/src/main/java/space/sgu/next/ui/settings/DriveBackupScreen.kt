package space.sgu.next.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import space.sgu.next.core.platform.PlatformBridge
import space.sgu.next.core.storage.AtomicFileStore
import space.sgu.next.data.backup.BackupPreview
import space.sgu.next.data.backup.BackupRepository
import space.sgu.next.data.drive.GoogleDriveService
import space.sgu.next.ui.components.GroupedCardRow
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.components.SectionHeader
import space.sgu.next.ui.theme.NamiColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class PendingRestore(
    val sourceLabel: String,
    val rawJson: String,
    val preview: BackupPreview,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveBackupScreen(
    driveService: GoogleDriveService,
    backupRepository: BackupRepository,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val driveState by driveService.state.collectAsState()
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var showOAuthSetup by remember(driveState.clientIdConfigured) { mutableStateOf(!driveState.clientIdConfigured) }
    var clientIdInput by remember { mutableStateOf("") }
    var clientSecretInput by remember { mutableStateOf("") }
    var includeSecrets by remember { mutableStateOf(true) }

    var busy by remember { mutableStateOf(false) }
    var loginJob by remember { mutableStateOf<Job?>(null) }
    var pendingAuthUrl by remember { mutableStateOf<String?>(null) }
    var statusOk by remember { mutableStateOf<Boolean?>(null) }
    var statusText by remember { mutableStateOf("") }
    var pendingRestore by remember { mutableStateOf<PendingRestore?>(null) }

    fun setStatus(ok: Boolean?, message: String) {
        statusOk = ok
        statusText = message
    }

    Scaffold(
        containerColor = NamiColors.Bg,
        topBar = {
            NamiTopBar(
                title = "구글 드라이브 · 백업",
                subtitle = "이미지를 제외한 모든 데이터 (설정·캐릭터·참고자료·템플릿·그림체)",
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
            item(key = "sec_drive") { SectionHeader("구글 드라이브 연동") }
            item(key = "drive_card") {
                val shape = RoundedCornerShape(16.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(shape)
                        .background(NamiColors.Card)
                        .border(1.dp, NamiColors.Line, shape)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = if (driveState.connected) Icons.Outlined.CloudDone else Icons.Outlined.Cloud,
                            contentDescription = null,
                            tint = if (driveState.connected) NamiColors.Accent else NamiColors.Sub,
                            modifier = Modifier.size(26.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (driveState.connected) {
                                    driveState.accountEmail.ifBlank { "구글 계정 연결됨" }
                                } else {
                                    "연결되지 않음"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = NamiColors.Ink,
                            )
                            Text(
                                text = if (driveState.connected) {
                                    val lastText = if (driveState.lastBackupAt > 0L) {
                                        "마지막 백업 ${formatTime(driveState.lastBackupAt)}"
                                    } else {
                                        "아직 백업하지 않음"
                                    }
                                    "폴더: ${driveState.folderName} / ${GoogleDriveService.BACKUP_FILE_NAME} · $lastText"
                                } else {
                                    "구글 드라이브에 '${GoogleDriveService.DRIVE_FOLDER_NAME}' 폴더를 만들어 단일 백업 파일을 덮어씁니다."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = NamiColors.Sub,
                            )
                        }
                    }

                    if (!driveState.connected) {
                        if (loginJob?.isActive == true) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = NamiColors.Ink,
                                )
                                Text(
                                    text = "브라우저에서 구글 로그인 완료를 기다리는 중…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = NamiColors.Ink,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = {
                                    loginJob?.cancel()
                                    loginJob = null
                                    pendingAuthUrl = null
                                    setStatus(null, "로그인을 취소했어요.")
                                }) {
                                    Text("취소", color = NamiColors.Sub)
                                }
                            }
                            if (!pendingAuthUrl.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(pendingAuthUrl.orEmpty()))
                                        setStatus(true, "로그인 주소를 클립보드에 복사했어요. 브라우저에 붙여넣어 진행하세요.")
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("브라우저가 안 열리면 로그인 주소 복사", color = NamiColors.Ink)
                                }
                            }
                        } else {
                            Button(
                                enabled = driveState.clientIdConfigured && !busy,
                                onClick = {
                                    setStatus(null, "구글 로그인을 여는 중…")
                                    loginJob = scope.launch {
                                        try {
                                            val result = driveService.signInWithBrowser { url ->
                                                pendingAuthUrl = url
                                                val opened = PlatformBridge.openBrowser?.invoke(url) == true
                                                if (!opened) {
                                                    setStatus(null, "브라우저를 자동으로 열지 못했어요. 아래 버튼으로 로그인 주소를 복사해 열어주세요.")
                                                }
                                            }
                                            pendingAuthUrl = null
                                            setStatus(true, "구글 드라이브 연결 완료 (${result.accountEmail.ifBlank { "계정 연결됨" }}) · '${result.folderName}' 폴더 준비됨")
                                        } catch (_: CancellationException) {
                                            pendingAuthUrl = null
                                        } catch (t: Throwable) {
                                            pendingAuthUrl = null
                                            setStatus(false, "구글 로그인 실패: ${t.message ?: t.javaClass.simpleName}")
                                        } finally {
                                            loginJob = null
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Outlined.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("구글 계정으로 로그인")
                            }
                        }
                    } else {
                        Button(
                            enabled = !busy,
                            onClick = {
                                busy = true
                                setStatus(null, "구글 드라이브 '${GoogleDriveService.DRIVE_FOLDER_NAME}' 폴더에 백업 중…")
                                scope.launch {
                                    runCatching { driveService.backupToDrive(includeSecrets = includeSecrets) }
                                        .onSuccess { res ->
                                            val verb = if (res.overwritten) "덮어쓰기 완료" else "새 백업 생성 완료"
                                            val kb = (res.bytes / 1024).coerceAtLeast(1)
                                            setStatus(true, "드라이브 백업 $verb (${res.fileName} · ${kb}KB)")
                                        }
                                        .onFailure { t ->
                                            setStatus(false, "드라이브 백업 실패: ${t.message ?: t.javaClass.simpleName}")
                                        }
                                    busy = false
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (busy) "작업 중…" else "구글 드라이브에 백업 (덮어쓰기)")
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                enabled = !busy,
                                onClick = {
                                    busy = true
                                    setStatus(null, "구글 드라이브 '${GoogleDriveService.DRIVE_FOLDER_NAME}' 폴더 확인 및 백업 불러오는 중…")
                                    scope.launch {
                                        runCatching { driveService.fetchBackupFromDrive() }
                                            .onSuccess { dl ->
                                                if (dl.rawJson == null || dl.preview == null) {
                                                    setStatus(
                                                        null,
                                                        "구글 드라이브에 '${GoogleDriveService.DRIVE_FOLDER_NAME}' 폴더를 준비했지만 아직 백업 파일이 없어요. 먼저 백업을 실행해 주세요.",
                                                    )
                                                } else {
                                                    setStatus(true, "드라이브에서 '${dl.fileName}' 불러오기 완료. 내용을 확인 후 복원하세요.")
                                                    pendingRestore = PendingRestore(
                                                        sourceLabel = "구글 드라이브 (${dl.fileName})",
                                                        rawJson = dl.rawJson,
                                                        preview = dl.preview,
                                                    )
                                                }
                                            }
                                            .onFailure { t ->
                                                setStatus(false, "드라이브 불러오기 실패: ${t.message ?: t.javaClass.simpleName}")
                                            }
                                        busy = false
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("백업 불러오기", color = NamiColors.Ink)
                            }

                            OutlinedButton(
                                enabled = !busy,
                                onClick = {
                                    scope.launch {
                                        driveService.disconnect()
                                        setStatus(null, "구글 드라이브 연결을 해제했어요.")
                                    }
                                },
                            ) {
                                Icon(Icons.Outlined.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp), tint = NamiColors.Sub)
                                Spacer(Modifier.width(6.dp))
                                Text("연결 해제", color = NamiColors.Sub)
                            }
                        }
                    }
                }
            }

            if (statusText.isNotBlank()) {
                item(key = "status_banner") {
                    val color = when (statusOk) {
                        true -> NamiColors.Ink
                        false -> NamiColors.Danger
                        null -> NamiColors.Sub
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = color,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                }
            }

            item(key = "sec_options") { SectionHeader("백업 옵션") }
            item(key = "opt_secrets") {
                GroupedCardRow(
                    index = 0,
                    total = 1,
                    title = "API 키 포함",
                    subtitle = if (includeSecrets) "백업 파일에 API 키를 포함합니다. 백업 파일 유출에 주의하세요." else "API 키는 빼고 설정·캐릭터·참고자료만 백업합니다.",
                    icon = Icons.Outlined.Key,
                    trailing = {
                        Switch(
                            checked = includeSecrets,
                            onCheckedChange = { includeSecrets = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = NamiColors.Ink,
                            ),
                        )
                    },
                )
            }

            item(key = "sec_oauth") { SectionHeader("Google OAuth 클라이언트 설정") }
            item(key = "oauth_setup_row") {
                GroupedCardRow(
                    index = 0,
                    total = 1,
                    title = if (driveState.clientIdConfigured) "클라이언트 ID 설정됨 (${driveState.clientIdPreview})" else "OAuth 클라이언트 ID 미설정",
                    subtitle = if (showOAuthSetup) "눌러서 접기" else "눌러서 클라이언트 ID 변경 · client_secret.json 불러오기",
                    icon = Icons.Outlined.Key,
                    onClick = { showOAuthSetup = !showOAuthSetup },
                )
            }

            if (showOAuthSetup) {
                item(key = "oauth_form") {
                    val shape = RoundedCornerShape(16.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .clip(shape)
                            .background(NamiColors.Card)
                            .border(1.dp, NamiColors.Line, shape)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Google Cloud Console → API 및 서비스 → 사용자 인증 정보 → OAuth 클라이언트 ID (유형: 데스크톱 앱)를 만들고, Google Drive API를 사용 설정하세요.",
                            style = MaterialTheme.typography.bodySmall,
                            color = NamiColors.Sub,
                        )
                        if (PlatformBridge.pickJsonFileToRead != null) {
                            OutlinedButton(
                                onClick = {
                                    PlatformBridge.pickJsonFileToRead?.invoke("Google OAuth client_secret.json 선택") { raw ->
                                        if (raw.isNullOrBlank()) return@invoke
                                        runCatching { driveService.parseClientSecretJson(raw) }
                                            .onSuccess { creds ->
                                                clientIdInput = creds.clientId
                                                clientSecretInput = creds.clientSecret
                                                scope.launch {
                                                    driveService.saveClientCredentials(creds.clientId, creds.clientSecret)
                                                    showOAuthSetup = false
                                                    setStatus(true, "OAuth 클라이언트 정보를 JSON에서 불러와 저장했어요.")
                                                }
                                            }
                                            .onFailure { t ->
                                                setStatus(false, "JSON 읽기 실패: ${t.message}")
                                            }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("client_secret.json 파일로 바로 입력", color = NamiColors.Ink)
                            }
                        }
                        OutlinedTextField(
                            value = clientIdInput,
                            onValueChange = { clientIdInput = it },
                            label = { Text("Client ID") },
                            placeholder = { Text("xxxx.apps.googleusercontent.com", color = NamiColors.Sub) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = NamiColors.Line,
                                focusedBorderColor = NamiColors.Ink,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = clientSecretInput,
                            onValueChange = { clientSecretInput = it },
                            label = { Text("Client Secret (데스크톱 앱 필수)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = NamiColors.Line,
                                focusedBorderColor = NamiColors.Ink,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            enabled = clientIdInput.isNotBlank() && !busy,
                            onClick = {
                                scope.launch {
                                    runCatching { driveService.saveClientCredentials(clientIdInput, clientSecretInput) }
                                        .onSuccess {
                                            showOAuthSetup = false
                                            setStatus(true, "OAuth 클라이언트 설정을 저장했어요. 이제 '구글 계정으로 로그인'을 눌러주세요.")
                                        }
                                        .onFailure { t ->
                                            setStatus(false, "저장 실패: ${t.message}")
                                        }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = NamiColors.Ink, contentColor = Color.White),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("클라이언트 설정 저장")
                        }
                    }
                }
            }

            if (PlatformBridge.pickJsonFileToRead != null || PlatformBridge.pickJsonFileToSave != null) {
                item(key = "sec_local") { SectionHeader("로컬 JSON 백업 파일 (호환)") }
                item(key = "local_export") {
                    GroupedCardRow(
                        index = 0,
                        total = 2,
                        title = "로컬 JSON 파일로 내보내기",
                        subtitle = "이미지를 제외한 모든 데이터를 .json 파일로 저장",
                        icon = Icons.Outlined.FileDownload,
                        onClick = {
                            if (busy) return@GroupedCardRow
                            val defaultName = "nami-next-backup-${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}.json"
                            PlatformBridge.pickJsonFileToSave?.invoke("백업 JSON 저장", defaultName) { targetFile ->
                                if (targetFile == null) return@invoke
                                busy = true
                                scope.launch {
                                    runCatching {
                                        val json = backupRepository.exportJson(includeSecrets = includeSecrets)
                                        AtomicFileStore.writeTextAtomic(targetFile, json)
                                    }.onSuccess {
                                        setStatus(true, "로컬 백업 저장 완료: ${targetFile.name}")
                                    }.onFailure { t ->
                                        setStatus(false, "내보내기 실패: ${t.message}")
                                    }
                                    busy = false
                                }
                            }
                        },
                    )
                }
                item(key = "local_import") {
                    GroupedCardRow(
                        index = 1,
                        total = 2,
                        title = "로컬 JSON 파일에서 불러오기",
                        subtitle = "기존 SGU / Nami next 설정 백업 JSON 복원 (중복 자동 병합)",
                        icon = Icons.Outlined.FileUpload,
                        onClick = {
                            if (busy) return@GroupedCardRow
                            PlatformBridge.pickJsonFileToRead?.invoke("백업 JSON 선택") { raw ->
                                if (raw.isNullOrBlank()) return@invoke
                                runCatching { backupRepository.inspectBackup(raw) }
                                    .onSuccess { preview ->
                                        pendingRestore = PendingRestore(
                                            sourceLabel = "로컬 JSON 파일",
                                            rawJson = raw,
                                            preview = preview,
                                        )
                                    }
                                    .onFailure { t ->
                                        setStatus(false, "파일을 읽지 못했어요: ${t.message}")
                                    }
                            }
                        },
                    )
                }
            }
        }
    }

    pendingRestore?.let { pending ->
        val p = pending.preview
        AlertDialog(
            onDismissRequest = { if (!busy) pendingRestore = null },
            containerColor = NamiColors.Card,
            title = { Text("백업 복원 확인") },
            text = {
                Text(
                    buildString {
                        append("${pending.sourceLabel}의 내용으로 복원할까요?\n\n")
                        append("• 캐릭터: ${p.characters}개\n")
                        append("• 참고자료: ${p.references}개 (중복 없이 병합)\n")
                        append("• 프로바이더: ${p.providers}개 · 모델: ${p.models}개\n")
                        append("• API 키: ${p.secrets}개\n")
                        append("• 템플릿: ${p.templates}개 · 그림체: ${p.styles}개\n")
                        if (p.exportedAt != null) {
                            append("\n백업 시각: ${formatTime(p.exportedAt)}")
                        }
                        append("\n\n기존 이미지는 유지되며, 복원 직전 로컬 안전 스냅샷을 남깁니다.")
                    },
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        val toRestore = pending
                        pendingRestore = null
                        busy = true
                        setStatus(null, "백업을 복원하는 중…")
                        scope.launch {
                            runCatching { backupRepository.importJson(toRestore.rawJson) }
                                .onSuccess { r ->
                                    setStatus(
                                        true,
                                        "복원 완료 · 캐릭터 ${r.characters}개, 참고자료 ${r.references}개, 프로바이더 ${r.providers}개, 모델 ${r.models}개, 키 ${r.secrets}개",
                                    )
                                }
                                .onFailure { t ->
                                    setStatus(false, "복원 실패: ${t.message}")
                                }
                            busy = false
                        }
                    },
                ) {
                    Text("복원", color = NamiColors.Ink)
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { pendingRestore = null }) {
                    Text("취소", color = NamiColors.Sub)
                }
            },
        )
    }
}

private fun formatTime(epochMillis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA).format(Date(epochMillis))
