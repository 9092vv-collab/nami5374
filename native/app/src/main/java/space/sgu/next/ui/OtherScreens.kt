package space.sgu.next.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Summarize
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Badge
import kotlinx.serialization.json.JsonPrimitive
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import space.sgu.next.data.Activation
import space.sgu.next.data.CharacterStore
import space.sgu.next.data.FakeData
import space.sgu.next.data.RefKind
import space.sgu.next.data.SettingsStore
import space.sgu.next.data.arr
import space.sgu.next.data.b
import space.sgu.next.data.o
import space.sgu.next.data.s
import space.sgu.next.data.sOrNull

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(open: (String) -> Unit) {
    val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior(rememberTopAppBarState())
    var editingCreator by remember { mutableStateOf(false) }
    var hideKeyOpen by remember { mutableStateOf(false) }
    var editingUser by remember { mutableStateOf(false) }
    val procs = SettingsStore.root.o("processors")
    val mainModel = SettingsStore.model(procs.o("main").sOrNull("modelId"))
    val subLabel = when {
        procs.o("sub").b("disabled") -> "서브 꺼짐"
        procs.o("sub").s("strategy") == "jev" -> "서브 Jev"
        else -> SettingsStore.model(procs.o("sub").sOrNull("modelId"))?.s("name")?.let { "서브 $it" } ?: "서브 미지정"
    }
    Scaffold(
        containerColor = Sgu.Bg,
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { SguTopBar(title = "설정", scrollBehavior = scroll) },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = 40.dp)) {
            item { SectionLabel("나") }
            item { GroupRow(0, 1, "프롬프트에 유저 설정 ({{user}})", subtitle = SettingsStore.root.s("userName").trim().let { if (it.isEmpty()) "비어 있음 · 작업실 프롬프트의 {{user}}가 그대로 나가요" else "작업실 프롬프트의 {{user}} → $it (카드 내용은 그대로)" },
                icon = Icons.Outlined.Badge, onClick = { editingUser = true }) }
            item { SectionLabel("실행") }
            item { GroupRow(0, 3, "프로세서 배정", subtitle = "메인 ${mainModel?.s("name") ?: "미지정"} · $subLabel", icon = Icons.Outlined.Tune, onClick = { open("processors") }) }
            item { GroupRow(1, 3, "프로바이더", subtitle = SettingsStore.providers.size.let { if (it == 0) "없음 · 눌러서 추가" else "${it}개 · " + SettingsStore.providers.joinToString(", ") { p -> p.s("name") } }, icon = Icons.Outlined.Key, onClick = { open("providers") }) }
            item { GroupRow(2, 3, "모델", subtitle = "등록된 모델 ${SettingsStore.models.size}개", icon = Icons.Outlined.Memory, onClick = { open("models") }) }
            item { SectionLabel("권한 · 프롬프트") }
            item { GroupRow(0, 4, "새 캐릭터 기본 권한", subtitle = "필드별 열람/편집 기본 등급", icon = Icons.Outlined.Shield, onClick = { open("permdefaults") }) }
            item { GroupRow(1, 4, "항목 설명", subtitle = "서브 프로세서가 판단할 때 보는 항목별 설명", icon = Icons.Outlined.Description, onClick = { open("fielddescs") }) }
            item {
                val presets = SettingsStore.root.arr("promptPresets")
                val active = presets.firstOrNull { it.s("id") == SettingsStore.root.s("activePromptPresetId") }?.s("name") ?: "-"
                GroupRow(2, 4, "프롬프트 프리셋", subtitle = "${presets.size}개 프리셋 · 기본값: $active", icon = Icons.Outlined.SmartToy, onClick = { open("promptpresets") })
            }
            item {
                val n = space.sgu.next.data.BuiltinPrompts.items.count { space.sgu.next.data.BuiltinPrompts.overridden(it.key) }
                GroupRow(3, 4, "내장 프롬프트", subtitle = "앱에 들어 있는 서브 판단 · 요약 · 출력 형식 문구" + if (n > 0) " · ${n}개 수정됨" else "", icon = Icons.Outlined.Description, onClick = { open("builtinprompts") })
            }
            item { SectionLabel("프로젝트 · 저장") }
            item { GroupRow(0, 4, "설명 글 표시", subtitle = "화면 곳곳의 회색 안내 글을 보여 줘요.",
                trailing = { SguSwitch(SettingsStore.root.b("showHints")) { v -> SettingsStore.update { it["showHints"] = JsonPrimitive(v) } } }) }
            item { GroupRow(1, 4, "제작자 이름", subtitle = SettingsStore.root.s("creatorName").trim().ifEmpty { "비워 두면 새 프로젝트의 제작자도 비어 있습니다" }, icon = Icons.Outlined.Badge, onClick = { editingCreator = true }) }
            item { GroupRow(2, 4, "되돌리기 버튼을 프로젝트명 아래에 표시", subtitle = "켜면 채팅 입력창 옆 대신 상단 프로젝트명 아래로 이동합니다.",
                trailing = { SguSwitch(SettingsStore.root.b("undoUnderTitle")) { v -> SettingsStore.update { it["undoUnderTitle"] = JsonPrimitive(v) } } }) }
            item { GroupRow(3, 4, "저장된 캐릭터", subtitle = "${CharacterStore.items.size}개 · 폴더 ${CharacterStore.folders.size}개", icon = Icons.Outlined.Folder) }
            if (Platform.desktop && DesktopHooks.setHideKey != null) {
                item { SectionLabel("PC") }
                item { GroupRow(0, 1, "숨기기 / 보이기", subtitle = "단축키 ${DesktopHooks.hideKey ?: "Ctrl+Alt+A"} · 어디서든 누르면 창을 작업표시줄까지 숨기고, 다시 누르면 맨 앞으로 불러와요. 숨겨도 백그라운드에서 계속 동작해요.",
                    icon = Icons.Outlined.Keyboard, onClick = { hideKeyOpen = true }) }
            }
            item { SectionLabel("기타") }
            item { GroupRow(0, 4, "백업 · 복원", subtitle = "드라이브 백업 · 설정 JSON 내보내기/가져오기", icon = Icons.Outlined.Backup, onClick = { open("backup") }) }
            item { GroupRow(1, 4, "백그라운드 작업 · 웹 검색", subtitle = if (SettingsStore.root.o("background").b("foregroundService", true)) "포그라운드 서비스 켜짐" else "포그라운드 서비스 꺼짐", icon = Icons.Outlined.Notifications, onClick = { open("background") }) }
            item { GroupRow(2, 4, "요청 로그", subtitle = "서브/메인 프로세서 요청과 응답", icon = Icons.Outlined.History, onClick = { open("logs") }) }
            item { GroupRow(3, 4, "RisuAI 프리셋 편집기", subtitle = ".risup 열기 · 고치기 · 저장, 작업실 프리셋으로 가져오기", icon = Icons.Outlined.EditNote, onClick = { open("risupreset") }) }
            item {
                Text(
                    "Nami next 0.9.90 · 캐릭터·스크립트·기타·로어북·설정·이미지·작업실·참고 자료·내보내기 작동",
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    style = MaterialTheme.typography.bodySmall, color = Sgu.Sub,
                )
            }
        }
        if (editingUser) NameDialog("프롬프트에 유저 설정", SettingsStore.root.s("userName"), "예: 자기",
            onDismiss = { editingUser = false }) { v -> SettingsStore.update { it["userName"] = JsonPrimitive(v.trim()) } }
        if (editingCreator) NameDialog("제작자 이름", SettingsStore.root.s("creatorName"), "비워 두면 새 프로젝트의 제작자도 비어 있습니다",
            onDismiss = { editingCreator = false }) { v -> SettingsStore.update { it["creatorName"] = JsonPrimitive(v.trim()) } }
        if (hideKeyOpen) HideKeyDialog { hideKeyOpen = false }
    }
}

/** PC판: 숨기기/보이기 단축키 고르기 (누른 조합을 그대로 받음). */
@Composable
private fun HideKeyDialog(onDismiss: () -> Unit) {
    var mods by remember { mutableStateOf(0) }
    var vk by remember { mutableStateOf(0) }
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    fun label(m: Int, k: Int) = buildString {
        if (m and 2 != 0) append("Ctrl+"); if (m and 1 != 0) append("Alt+"); if (m and 4 != 0) append("Shift+")
        append(DesktopHooks.keyName?.invoke(k) ?: "#$k")
    }
    val modKeys = setOf(16, 17, 18, 157, 524, 20)   // Shift Ctrl Alt Meta Win CapsLock
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("숨기기 / 보이기 단축키") },
        text = {
            Column {
                Text("지금: ${DesktopHooks.hideKey ?: "Ctrl+Alt+A"}", style = MaterialTheme.typography.bodyMedium, color = Sgu.Sub)
                Box(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(2.dp, Sgu.Ink, RoundedCornerShape(16.dp))
                    .focusRequester(fr).focusable()
                    .onPreviewKeyEvent { e ->
                        if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent true
                        val k = DesktopHooks.vkOf?.invoke(e) ?: 0
                        if (k != 0 && k !in modKeys) {
                            mods = (if (e.isCtrlPressed) 2 else 0) or (if (e.isAltPressed) 1 else 0) or (if (e.isShiftPressed) 4 else 0)
                            vk = k
                        }
                        true
                    }.padding(vertical = 22.dp), contentAlignment = Alignment.Center) {
                    Text(if (vk == 0) "여기서 새 단축키를 누르세요" else label(mods, vk), style = MaterialTheme.typography.titleMedium, color = if (vk == 0) Sgu.Sub else Sgu.Ink)
                }
                Text("Ctrl · Alt · Shift 중 하나 이상과 함께 눌러 주세요.", style = MaterialTheme.typography.bodySmall, color = Sgu.Sub, modifier = Modifier.padding(top = 8.dp))
                Text("기본값(Ctrl+Alt+A)으로", style = MaterialTheme.typography.bodyMedium, color = Sgu.Accent,
                    modifier = Modifier.padding(top = 10.dp).clickable { DesktopHooks.setHideKey?.invoke(3, 65); onDismiss() })
            }
        },
        confirmButton = { TextButton(onClick = { DesktopHooks.setHideKey?.invoke(mods, vk); onDismiss() }, enabled = vk != 0 && mods != 0) { Text("저장", color = if (vk != 0 && mods != 0) Sgu.Ink else Sgu.Sub) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소", color = Sgu.Sub) } },
        containerColor = Sgu.Bg,
    )
}
