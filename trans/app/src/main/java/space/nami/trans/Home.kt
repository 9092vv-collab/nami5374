package space.nami.trans

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable
fun App() {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var settings by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(K.bg).safeDrawingPadding().imePadding()) {
        val id = open
        if (id != null && Tr.meta(id) != null) GameScreen(id, onBack = { open = null }, onSettings = { settings = true })
        else HomeScreen(onOpen = { open = it }, onSettings = { settings = true })
    }
    if (settings) SettingsDialog(onClose = { settings = false })
}

// ---------- 작은 부품 (Claude 스타일) ----------
@Composable
private fun TopBar(title: String, sub: String? = null, onBack: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconBtn(Icons.AutoMirrored.Filled.ArrowBack, "뒤로", onClick = onBack) else Spacer(Modifier.padding(start = 8.dp))
        Column(Modifier.weight(1f).padding(start = 6.dp)) {
            Text(title, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = K.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, fontSize = 12.sp, color = K.sub, maxLines = 1)
        }
        actions()
    }
}

@Composable
private fun CardBox(onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(K.card).border(1.dp, K.line, RoundedCornerShape(14.dp))
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(14.dp)) { content() }
}

@Composable
private fun Button(text: String, filled: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (filled) androidx.compose.ui.graphics.Color.White else if (enabled) K.text else K.line,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (filled && enabled) K.accent else if (filled) K.line else K.card)
            .border(1.dp, if (filled) androidx.compose.ui.graphics.Color.Transparent else K.line, RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp))
}

@Composable
private fun Label(t: String) = Text(t, fontSize = 13.sp, color = K.sub, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))

@Composable
private fun Hint(t: String) = Text(t, fontSize = 12.sp, color = K.sub, lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))

// ---------- 홈: 게임 목록 ----------
@Composable
private fun HomeScreen(onOpen: (String) -> Unit, onSettings: () -> Unit) {
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val rev = Tr.rev
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val id = Tr.addGame(uri)
        if (id == null) Toast.makeText(ctx, "쯔꾸르 MV/MZ 게임 폴더가 아니에요. www 폴더나 data 폴더가 든 폴더를 골라 주세요.", Toast.LENGTH_LONG).show()
        else onOpen(id)
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("Nami 번역", "쯔꾸르 MV·MZ 게임 번역") { IconBtn(Icons.Outlined.Settings, "API 설정", onClick = onSettings) }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            item {
                if (Api.current() == null) CardBox(onClick = onSettings) {
                    Column {
                        Text("먼저 API를 설정해 주세요", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = K.text)
                        Text("프로바이더(버텍스 등)와 모델을 추가하면 번역할 수 있어요 ›", fontSize = 12.sp, color = K.sub)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Button("+ 게임 폴더 추가", filled = true) { pick.launch(null) }
                Hint("게임 폴더(www가 든 폴더), www 폴더, data 폴더 중 아무거나 골라도 돼요.")
                Label("게임")
            }
            items(Tr.games(), key = { it.optString("id") }) { g ->
                CardBox(onClick = { onOpen(g.optString("id")) }) {
                    Column {
                        Text(g.optString("name"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = K.text)
                        Text(statusLine(g), fontSize = 12.sp, color = K.sub)
                    }
                }
            }
        }
    }
}

private fun statusLine(g: JSONObject): String {
    val total = g.optInt("total"); val done = g.optInt("done")
    if (total == 0) return "아직 글을 뽑지 않았어요"
    return "번역 $done / $total" + (if (g.has("appliedAt")) " · 게임에 적용됨" else "")
}

// ---------- 게임 화면 ----------
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GameScreen(id: String, onBack: () -> Unit, onSettings: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_VARIABLE") val rev = Tr.rev
    val g = Tr.meta(id) ?: return
    BackHandler(onBack = onBack)
    var busy by remember { mutableStateOf<String?>(null) }
    var glossary by remember(id) { mutableStateOf(g.optString("glossary")) }
    var filter by remember { mutableStateOf(0) }   // 0 전체 · 1 미번역 · 2 건너뜀
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    var ask by remember { mutableStateOf<String?>(null) }   // delete / restore / clear
    var promptOpen by remember { mutableStateOf(false) }
    val running = Tr.running(id)
    val entries = remember(Tr.rev, id) { Tr.entries(id).let { a -> (0 until a.length()).map { a.getJSONObject(it) } } }
    val shown = entries.filter { (filter == 0 || (filter == 1 && !it.has("t")) || (filter == 2 && !it.has("t") && it.has("x"))) && (query.isBlank() || it.optString("s").contains(query, true) || it.optString("t").contains(query, true)) }

    fun task(label: String, block: suspend () -> String) {
        busy = label
        scope.launch {
            val msg = runCatching { block() }.getOrElse { it.message ?: "실패" }
            busy = null
            Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(g.optString("name"), statusLine(g), onBack = onBack) {
            IconBtn(Icons.Outlined.Settings, "API 설정", onClick = onSettings)
            IconBtn(Icons.Outlined.Delete, "삭제", onClick = { ask = "delete" })
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            item {
                Column(Modifier.widthIn(max = 720.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(if (g.optInt("total") == 0) "1. 글 뽑기" else "글 다시 뽑기", filled = g.optInt("total") == 0, enabled = busy == null && !running) {
                            task("뽑는 중") { "글 ${Tr.extract(id)}개를 뽑았어요 (기존 번역은 유지)" }
                        }
                        if (running) Button("번역 중지", filled = true) { Tr.stop(id) }
                        else Button("2. 번역 시작", filled = g.optInt("total") > 0 && g.optInt("done") < g.optInt("total"), enabled = busy == null && g.optInt("total") > 0) {
                            if (Api.current() == null) onSettings() else Tr.start(id)
                        }
                        Button("3. 게임에 적용", filled = g.optInt("done") > 0 && !g.has("appliedAt"), enabled = busy == null && !running && g.optInt("done") > 0) {
                            task("적용 중") { "파일 ${Tr.applyToGame(id)}개에 번역을 넣었어요" }
                        }
                        if (Tr.hasBackup(id)) Button("원본으로 되돌리기", enabled = busy == null && !running) { ask = "restore" }
                    }
                    (busy ?: Tr.progress[id])?.let { Hint("$it…") }
                    Tr.error[id]?.let { e -> Text(e, fontSize = 13.sp, color = K.danger, modifier = Modifier.padding(top = 8.dp).clickable { Tr.error.remove(id) }) }
                    Hint("원본은 처음 뽑을 때 앱 안에 백업해 둬요. 적용은 늘 백업한 원본에 번역을 넣어서 써요. 번역이 일부만 돼 있어도 적용할 수 있어요.")

                    Label("번역 프롬프트 (모든 게임 공통)")
                    CardBox(onClick = { promptOpen = true }) {
                        Column {
                            Text(Tr.prompt().trim().lineSequence().firstOrNull().orEmpty(), fontSize = 14.sp, color = K.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(if (Tr.isDefaultPrompt()) "기본값 · 눌러서 고치기 ›" else "직접 고친 프롬프트 · 눌러서 고치기 ›", fontSize = 12.sp, color = K.sub, modifier = Modifier.padding(top = 4.dp))
                        }
                    }

                    Label("용어집 (원문 = 번역, 한 줄에 하나)")
                    Field(glossary, { glossary = it; Tr.patch(id, "glossary", it) }, "예: アリス = 앨리스", Modifier.fillMaxWidth(), singleLine = false, minLines = 3)
                    Hint("캐릭터 이름처럼 늘 똑같이 옮길 말을 적어 두면 번역할 때 같이 보내요.")

                    Label("검수 (${entries.count { it.has("t") }} / ${entries.size})")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Seg(listOf("전체", "미번역", "건너뜀"), filter) { filter = it }
                        Spacer(Modifier.weight(1f))
                        if (entries.any { it.has("t") }) Text("번역 전부 지우기", fontSize = 13.sp, color = K.danger, modifier = Modifier.clickable { ask = "clear" }.padding(6.dp))
                    }
                    Field(query, { query = it }, "검색", Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp))
                }
            }
            items(shown.take(500), key = { it.optString("s") }) { e ->
                CardBox(onClick = { editing = e }) {
                    Column {
                        Text("${e.optString("k")} · ${e.optString("w")}", fontSize = 11.sp, color = K.sub)
                        Text(e.optString("s"), fontSize = 14.sp, color = K.sub, modifier = Modifier.padding(top = 2.dp))
                        Text(if (e.has("t")) e.optString("t") else "(아직 번역 안 됨)", fontSize = 15.sp, color = if (e.has("t")) K.text else K.line, modifier = Modifier.padding(top = 4.dp))
                        if (!e.has("t") && e.has("x")) Text("건너뜀: " + e.optString("x"), fontSize = 12.sp, color = K.danger, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            item {
                if (shown.size > 500) Hint("앞의 500개만 보여요. 검색으로 좁혀 주세요.")
                Spacer(Modifier.height(40.dp))
            }
        }
    }

    editing?.let { e ->
        var t by remember(e.optString("s")) { mutableStateOf(e.optString("t")) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("번역 고치기", fontSize = 17.sp) },
            text = {
                Column {
                    Text(e.optString("s"), fontSize = 14.sp, color = K.sub, modifier = Modifier.padding(bottom = 10.dp))
                    Field(t, { t = it }, "번역", Modifier.fillMaxWidth(), singleLine = false, minLines = 3)
                }
            },
            confirmButton = { TextButton(onClick = { Tr.setTranslation(id, e.optString("s"), t); editing = null }) { Text("저장", color = K.accent) } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("취소", color = K.sub) } },
            containerColor = K.bg,
        )
    }
    if (promptOpen) {
        var t by remember { mutableStateOf(Tr.prompt()) }
        AlertDialog(
            onDismissRequest = { promptOpen = false },
            title = { Text("번역 프롬프트", fontSize = 17.sp) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Field(t, { t = it }, "AI에게 보내는 번역 지시", Modifier.fillMaxWidth(), singleLine = false, minLines = 8)
                    Hint("뒤에 답 형식(JSON)과 이 게임의 용어집은 앱이 자동으로 붙여요. 비우거나 기본값으로 되돌리면 처음 프롬프트를 써요.")
                    Text("기본값으로 되돌리기", fontSize = 13.sp, color = K.accent, modifier = Modifier.clickable { t = Tr.DEFAULT_PROMPT }.padding(vertical = 8.dp))
                }
            },
            confirmButton = { TextButton(onClick = { Tr.setPrompt(t); promptOpen = false }) { Text("저장", color = K.accent) } },
            dismissButton = { TextButton(onClick = { promptOpen = false }) { Text("취소", color = K.sub) } },
            containerColor = K.bg,
        )
    }
    ask?.let { a ->
        AlertDialog(
            onDismissRequest = { ask = null },
            title = { Text(when (a) { "delete" -> "이 게임을 목록에서 지울까요?"; "restore" -> "게임을 원본으로 되돌릴까요?"; else -> "번역을 전부 지울까요?" }, fontSize = 17.sp) },
            text = { Text(when (a) {
                "delete" -> "앱 안의 번역과 백업만 지워요. 게임 파일은 그대로예요. 적용한 번역을 빼려면 먼저 '원본으로 되돌리기'를 해 주세요."
                "restore" -> "게임 data 폴더를 백업해 둔 원본으로 덮어써요. 앱 안의 번역은 남아요."
                else -> "앱 안의 번역이 모두 지워져요. 게임에 이미 적용한 건 그대로예요."
            }, fontSize = 14.sp) },
            confirmButton = { TextButton(onClick = {
                ask = null
                when (a) {
                    "delete" -> { Tr.delete(id); onBack() }
                    "restore" -> task("되돌리는 중") { "파일 ${Tr.restore(id)}개를 원본으로 되돌렸어요" }
                    else -> Tr.clearAll(id)
                }
            }) { Text(if (a == "restore") "되돌리기" else "지우기", color = K.danger) } },
            dismissButton = { TextButton(onClick = { ask = null }) { Text("취소", color = K.sub) } },
            containerColor = K.bg,
        )
    }
}
