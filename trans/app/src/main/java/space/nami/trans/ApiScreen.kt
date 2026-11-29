package space.nami.trans

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import org.json.JSONObject
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp

/** API settings like Nami next: providers (Vertex AI, Anthropic) → models, plus which model the AI uses. */
@Composable
fun SettingsDialog(onClose: () -> Unit) {
    // route: "" home · "p:<provider>" · "m:<model>" · "ps:<preset>" · "b:<preset>:<block>"
    val stack = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    fun go(r: String) { stack.add(r) }
    fun back() { if (stack.isNotEmpty()) stack.removeAt(stack.size - 1) else onClose() }
    Dialog(onDismissRequest = { back() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(K.bg).safeDrawingPadding().imePadding()) {
            @Suppress("UNUSED_VARIABLE") val rev = Api.rev + Logs.rev
            val r = stack.lastOrNull() ?: ""
            val parts = r.split(":")
            when {
                parts[0] == "p" && Api.provider(parts[1]) != null -> ProviderPage(parts[1], onBack = { back() }, onModel = { go("m:$it") })
                parts[0] == "m" && Api.model(parts[1]) != null -> ModelPage(parts[1], onBack = { back() })
                r == "logs" -> LogsPage(onBack = { back() })
                else -> ApiHome(onClose = onClose, onOpen = { go("p:$it") }, onModel = { go("m:$it") }, onLogs = { go("logs") })
            }
        }
    }
}

@Composable
private fun Header(title: String, back: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBtn(if (back) Icons.AutoMirrored.Filled.ArrowBack else Icons.Filled.Close, if (back) "뒤로" else "닫기") { onClick() }
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = K.text)
    }
}

@Composable
private fun Label(t: String) = Text(t, fontSize = 13.sp, color = K.sub, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))

@Composable
private fun Hint(t: String) = Text(t, fontSize = 12.sp, color = K.sub, lineHeight = 17.sp, modifier = Modifier.padding(top = 6.dp))

@Composable
private fun Card(onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(K.card).border(1.dp, K.line, RoundedCornerShape(14.dp))
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 16.dp, vertical = 14.dp)) { content() }
}

@Composable
private fun Btn(text: String, filled: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        color = if (!enabled) K.sub else if (filled) Color.White else K.text,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (filled && enabled) K.accent else if (filled) K.line else K.card)
            .border(1.dp, if (filled) Color.Transparent else K.line, RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp))
}

@Composable
private fun Input(value: String, onChange: (String) -> Unit, placeholder: String, password: Boolean = false, single: Boolean = true) {
    OutlinedTextField(value, onChange, placeholder = { Text(placeholder, color = K.sub) }, singleLine = single, minLines = if (single) 1 else 3,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = K.accent, unfocusedBorderColor = K.line, focusedContainerColor = K.card, unfocusedContainerColor = K.card))
}

@Composable
private fun Result(ok: Boolean?, text: String) {
    if (text.isBlank()) return
    Text(text, fontSize = 13.sp, lineHeight = 18.sp, color = when (ok) { true -> Color(0xFF2E7D4F); false -> K.danger; null -> K.sub },
        modifier = Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(when (ok) { true -> Color(0xFFE6F3EA); false -> Color(0xFFFBE9E7); null -> K.panel }).padding(horizontal = 12.dp, vertical = 9.dp))
}

@Composable
private fun Radio(on: Boolean) {
    Box(Modifier.size(20.dp).clip(CircleShape).border(2.dp, if (on) K.accent else K.line, CircleShape), contentAlignment = Alignment.Center) {
        if (on) Box(Modifier.size(10.dp).clip(CircleShape).background(K.accent))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApiHome(onClose: () -> Unit, onOpen: (String) -> Unit, onModel: (String) -> Unit, onLogs: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val rev = Api.rev
    val clip = LocalClipboardManager.current
    var adding by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Header("API 설정", back = false, onClick = onClose)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                Label("AI가 쓸 모델")
                val models = Api.models()
                if (models.isEmpty()) Hint("아직 모델이 없어요. 아래에서 프로바이더를 추가하고 모델을 넣어주세요.")
                val cur = Api.current()?.optString("id")
                models.forEach { m ->
                    val mid = m.optString("id")
                    Card(onClick = { onModel(mid) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.clip(CircleShape).clickable { Api.select(mid) }.padding(4.dp)) { Radio(mid == cur) }
                            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                Text(Api.label(m), fontSize = 15.sp, color = K.text)
                                Text(modelSummary(m), fontSize = 12.sp, color = K.sub)
                            }
                            Text("설정 ›", fontSize = 13.sp, color = K.sub)
                        }
                    }
                }
                if (models.isNotEmpty()) Hint("동그라미 = AI가 쓸 모델. 카드를 누르면 스트리밍·추론 설정이에요.")
                Card(onClick = onLogs) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("요청 로그", fontSize = 15.sp, color = K.text)
                            val last = Logs.entries().firstOrNull()
                            Text(if (last == null) "AI에 보낸 요청과 응답 · 토큰·캐시" else "최근: " + (Logs.usageLine(last.optJSONObject("usage")).ifBlank { last.optString("model") }),
                                fontSize = 12.sp, color = K.sub, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                        Text("열기 ›", fontSize = 13.sp, color = K.sub)
                    }
                }
                Label("프로바이더")
                Api.providers().forEach { p ->
                    val pid = p.optString("id")
                    Card(onClick = { onOpen(pid) }) {
                        Column {
                            Text(p.optString("name"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = K.text)
                            val keyText = if (p.optString("preset") == "vertex") (if (Api.hasKey(pid)) "서비스 계정 저장됨" else "서비스 계정 없음") else (if (Api.hasKey(pid)) "키 저장됨" else "키 없음")
                            Text("${Api.preset(p.optString("preset")).name} · $keyText · 모델 ${Api.modelsOf(pid).size}개", fontSize = 12.sp, color = K.sub)
                        }
                    }
                }
                if (!adding) Btn("+ 프로바이더 추가", filled = true) { adding = true }
                else {
                    Api.PRESETS.forEach { pr ->
                        Card(onClick = { adding = false; onOpen(Api.addProvider(pr.id)) }) {
                            Column {
                                Text(pr.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = K.text)
                                Text(pr.desc, fontSize = 12.sp, color = K.sub)
                            }
                        }
                    }
                    Btn("취소") { adding = false }
                }
                Hint("키는 이 폰의 보안 저장소에 암호화해서 보관해요. 화면에 다시 보이지 않아요.")
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProviderPage(pid: String, onBack: () -> Unit, onModel: (String) -> Unit) {
    @Suppress("UNUSED_VARIABLE") val rev = Api.rev
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    val p = Api.provider(pid) ?: return
    val isVertex = p.optString("preset") == "vertex"
    val preset = Api.preset(p.optString("preset"))
    var name by remember(pid) { mutableStateOf(p.optString("name")) }
    var projectId by remember(pid) { mutableStateOf(p.optString("projectId")) }
    var email by remember(pid) { mutableStateOf(p.optString("clientEmail")) }
    var location by remember(pid) { mutableStateOf(p.optString("location")) }
    var keyInput by remember(pid) { mutableStateOf("") }
    var saJson by remember(pid) { mutableStateOf("") }
    var newModel by remember(pid) { mutableStateOf("") }
    var check by remember(pid) { mutableStateOf<Pair<Boolean?, String>>(null to "") }
    var busy by remember(pid) { mutableStateOf(false) }
    var atPaste by remember(pid) { mutableStateOf(false) }
    var tests by remember(pid) { mutableStateOf(mapOf<String, Pair<Boolean?, String>>()) }
    var confirmDel by remember(pid) { mutableStateOf(false) }

    fun runCheck(lead: String = "") {
        busy = true; atPaste = lead.isNotEmpty(); check = null to (lead + "연결 확인하는 중…")
        scope.launch {
            val t0 = System.currentTimeMillis()
            check = try { true to (lead + Api.check(pid) + secs(t0)) } catch (e: Exception) { false to (lead + (e.message ?: e.javaClass.simpleName)) }
            busy = false
        }
    }

    fun useJson(s: String): Boolean {
        val sa = Api.Vertex.parseServiceAccount(s) ?: return false
        val (pj, mail, pk) = sa
        projectId = pj; email = mail
        Api.patchProvider(pid, "projectId", pj); Api.patchProvider(pid, "clientEmail", mail)
        if (location.isBlank()) { location = "global"; Api.patchProvider(pid, "location", "global") }
        Api.setKey(pid, pk)
        saJson = ""
        runCheck("서비스 계정을 저장했어요 ($mail)\n")
        return true
    }

    Column(Modifier.fillMaxSize()) {
        Header(p.optString("name"), back = true, onClick = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                Text(preset.desc, fontSize = 13.sp, color = K.sub, lineHeight = 18.sp)
                Label("이름")
                Input(name, { name = it; Api.patchProvider(pid, "name", it) }, preset.name)

                if (isVertex) {
                    if (Api.hasKey(pid) && projectId.isNotBlank()) Text("저장됨 · $projectId · ${email.ifBlank { "?" }}", fontSize = 13.sp, color = Color(0xFF2E7D4F), modifier = Modifier.padding(top = 8.dp))
                    Label("서비스 계정 JSON (제일 쉬워요)")
                    Btn("클립보드에서 붙여넣기", filled = true) {
                        val t = clip.getText()?.text ?: ""
                        atPaste = true
                        if (t.isBlank()) check = false to "클립보드가 비어 있어요. JSON 파일 내용을 복사한 뒤 눌러주세요."
                        else if (!useJson(t)) check = false to "서비스 계정 JSON으로 읽지 못했어요. project_id · client_email · private_key가 들어 있는 파일 전체를 복사했는지 확인해 주세요."
                    }
                    Spacer(Modifier.height(8.dp))
                    Input(saJson, { s ->
                        saJson = s
                        if (!useJson(s) && s.trim().startsWith("{") && s.trim().endsWith("}")) {
                            atPaste = true
                            check = false to "서비스 계정 JSON으로 읽지 못했어요. project_id · client_email · private_key가 있는지 확인해 주세요."
                        }
                    }, "또는 여기에 직접 붙여넣기", single = false)
                    if (atPaste) Result(check.first, check.second)
                    Label("또는 직접 입력")
                    Input(projectId, { projectId = it; Api.patchProvider(pid, "projectId", it.trim()) }, "Project ID")
                    Input(email, { email = it; Api.patchProvider(pid, "clientEmail", it.trim()) }, "Client Email")
                    Input(location, { location = it; Api.patchProvider(pid, "location", it.trim()) }, "지역: global 또는 us-central1 등")
                    Label("Private Key" + if (Api.hasKey(pid)) " · 저장됨" else "")
                    Input(keyInput, { keyInput = it }, "-----BEGIN PRIVATE KEY-----", single = false)
                    Hint("서비스 계정에 'Vertex AI User' 역할이 있어야 하고, 프로젝트에서 Vertex AI API가 켜져 있어야 해요. 지역은 global이 기본이에요.")
                } else {
                    Label("API 키" + if (Api.hasKey(pid)) " · 저장됨" else "")
                    Input(keyInput, { keyInput = it }, "sk-ant-...", password = true)
                }
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn("키 저장", filled = true, enabled = keyInput.isNotBlank()) {
                        Api.setKey(pid, if (isVertex) Api.Vertex.normalizeKey(keyInput) else Api.cleanKey(keyInput))
                        keyInput = ""; runCheck()
                    }
                    if (Api.hasKey(pid)) Btn("키 삭제") { Api.removeKey(pid); check = null to "" }
                    Btn(if (busy) "확인 중…" else "연결 확인", enabled = !busy) { runCheck() }
                }
                if (!atPaste) Result(check.first, check.second)

                Label("모델")
                val cur = Api.current()?.optString("id")
                Api.modelsOf(pid).forEach { m ->
                    val mid = m.optString("id")
                    Card(onClick = { onModel(mid) }) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.clip(CircleShape).clickable { Api.select(mid) }.padding(4.dp)) { Radio(mid == cur) }
                                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                    Text(m.optString("modelId"), fontSize = 15.sp, color = K.text)
                                    Text(modelSummary(m), fontSize = 12.sp, color = K.sub)
                                }
                                Text("테스트", fontSize = 13.sp, color = K.accent, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                                        tests = tests + (mid to (null to "보내는 중…"))
                                        scope.launch {
                                            val t0 = System.currentTimeMillis()
                                            val r = try { true to ("응답: " + Api.testModel(mid) + secs(t0)) } catch (e: Exception) { false to ((e.message ?: "실패") + secs(t0)) }
                                            tests = tests + (mid to r)
                                        }
                                    }.padding(horizontal = 10.dp, vertical = 6.dp))
                                IconBtn(Icons.Filled.Delete, "모델 지우기") { Api.removeModel(mid) }
                            }
                            tests[mid]?.let { (ok, t) -> Result(ok, t) }
                        }
                    }
                }
                Input(newModel, { newModel = it }, "모델 ID (예: ${preset.models.first()})")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Btn("추가", filled = true, enabled = newModel.isNotBlank()) { Api.addModel(pid, newModel.trim()); newModel = "" }
                    preset.models.filter { s -> Api.modelsOf(pid).none { it.optString("modelId") == s } }.forEach { s ->
                        Pill(s) { Api.addModel(pid, s) }
                    }
                }
                Hint("동그라미 = AI가 쓸 모델. 카드를 누르면 스트리밍·추론 설정이에요.")

                Spacer(Modifier.height(28.dp))
                Text(if (confirmDel) "정말 지울까요? 한 번 더 누르세요" else "이 프로바이더 지우기", fontSize = 14.sp, color = K.danger,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                        if (!confirmDel) confirmDel = true else { Api.removeProvider(pid); onBack() }
                    }.padding(horizontal = 6.dp, vertical = 8.dp))
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

private fun secs(t0: Long) = " · %.1f초".format((System.currentTimeMillis() - t0) / 1000f)

private fun modelSummary(m: JSONObject): String {
    val th = Api.thinking(m)
    val a = mutableListOf<String>()
    a += if (!Api.stream(m)) "한 번에 받기(스트리밍 끔)" else if (Api.atOnce(m)) "스트리밍 · 한 번에 불러오기" else "스트리밍"
    a += if (th.optBoolean("enabled")) "추론 " + (th.optString("effort").ifBlank { th.optInt("budget", 0).takeIf { it > 0 }?.toString() ?: "켬" }) else "추론 끔"
    return a.joinToString(" · ")
}

@Composable
private fun SwitchRow(title: String, sub: String, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Card(onClick = if (enabled) ({ onChange(!on) }) else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, color = if (enabled) K.text else K.sub)
                Text(sub, fontSize = 12.sp, color = K.sub, lineHeight = 17.sp)
            }
            androidx.compose.material3.Switch(on, onChange, enabled = enabled,
                colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = K.accent, checkedThumbColor = Color.White))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelPage(mid: String, onBack: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val rev = Api.rev
    val scope = rememberCoroutineScope()
    val m = Api.model(mid) ?: return
    val p = Api.provider(m.optString("providerId"))
    val gemini = p?.optString("preset") == "vertex"
    val th = Api.thinking(m)
    var modelId by remember(mid) { mutableStateOf(m.optString("modelId")) }
    var maxTok by remember(mid) { mutableStateOf(m.optInt("maxTokens", 0).takeIf { it > 0 }?.toString() ?: "") }
    var budget by remember(mid) { mutableStateOf(th.optInt("budget", 0).takeIf { it > 0 }?.toString() ?: "") }
    var test by remember(mid) { mutableStateOf<Pair<Boolean?, String>>(null to "") }
    var confirmDel by remember(mid) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Header(m.optString("modelId"), back = true, onClick = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                Text(p?.optString("name") ?: "프로바이더 없음", fontSize = 13.sp, color = K.sub)
                val cur = Api.current()?.optString("id") == mid
                Spacer(Modifier.height(8.dp))
                if (cur) Text("지금 AI가 쓰는 모델이에요", fontSize = 13.sp, color = Color(0xFF2E7D4F))
                else Btn("이 모델 쓰기", filled = true) { Api.select(mid) }

                Label("모델 ID")
                Input(modelId, { modelId = it; if (it.isNotBlank()) Api.patchModel(mid, "modelId", it.trim()) }, "모델 ID")
                Label("최대 출력 토큰")
                Input(maxTok, { v -> maxTok = v.filter(Char::isDigit).take(6); Api.patchModel(mid, "maxTokens", maxTok.toIntOrNull()) },
                    if (gemini) "비우면 32768" else "비우면 8000")

                Label("동작")
                SwitchRow("스트리밍", "답을 받는 대로 화면에 바로 보여줘요.", Api.stream(m)) { Api.patchModel(mid, "stream", it) }
                SwitchRow("한 번에 불러오기", "서버에선 스트리밍으로 받되, 화면에는 끝난 뒤 한 번에 보여줘요. 폰 부하가 줄어요.",
                    Api.atOnce(m), enabled = Api.stream(m)) { Api.patchModel(mid, "atOnce", it) }
                Hint("스트리밍을 끄면 한 번에 받기(답이 다 만들어질 때까지 기다렸다가 받음)예요.")
                if (gemini) SwitchRow("JSON 강제", "답을 꼭 JSON 형식으로만 받아요. 평소엔 꺼 두고, 이 모델이 형식을 자꾸 틀릴 때만 켜세요. 프리필을 쓰면 켜 둬도 꺼져요.",
                    Api.jsonMode(m)) { Api.patchModel(mid, "jsonMode", it) }
                SwitchRow("추론 (thinking)", if (gemini) "Gemini thinkingConfig — 2.x는 토큰 예산, 3 이상은 강도(레벨)" else "Claude thinking — 토큰 예산",
                    th.optBoolean("enabled")) { Api.patchThinking(mid, "enabled", it) }
                if (th.optBoolean("enabled")) {
                    if (gemini) {
                        Label("추론 강도 (Gemini 3 이상)")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Pill("미지정", on = th.optString("effort").isBlank()) { Api.patchThinking(mid, "effort", null) }
                            Api.EFFORTS.forEach { e -> Pill(e, on = th.optString("effort") == e) { Api.patchThinking(mid, "effort", e) } }
                        }
                        Hint("미지정이면 모델 기본값(보통 high)이에요. 하이드로겐이 느리면 low나 medium으로 낮춰 보세요. xhigh는 하이드로겐 전용이에요.")
                    }
                    Label(if (gemini) "추론 토큰 예산 (Gemini 2.x)" else "추론 토큰 예산")
                    Input(budget, { v -> budget = v.filter(Char::isDigit).take(6); Api.patchThinking(mid, "budget", budget.toIntOrNull()) },
                        if (gemini) "비우면 모델 기본값" else "비우면 4000 (최소 1024)")
                    Hint("추론 과정은 채팅에서 '생각 보기'로 펼쳐 볼 수 있어요.")
                } else if (gemini) Hint("끄면 생각 설정을 보내지 않아요(모델 기본값). Gemini 3 이상은 완전히 끌 수 없어요.")

                Label("테스트")
                Btn("연결 테스트") {
                    test = null to "보내는 중…"
                    scope.launch {
                        val t0 = System.currentTimeMillis()
                        test = try { true to ("응답: " + Api.testModel(mid) + secs(t0)) } catch (e: Exception) { false to ((e.message ?: "실패") + secs(t0)) }
                    }
                }
                Result(test.first, test.second)

                Spacer(Modifier.height(28.dp))
                Text(if (confirmDel) "정말 지울까요? 한 번 더 누르세요" else "이 모델 지우기", fontSize = 14.sp, color = K.danger,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable { if (!confirmDel) confirmDel = true else { Api.removeModel(mid); onBack() } }
                        .padding(horizontal = 6.dp, vertical = 8.dp))
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LogsPage(onBack: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val rev = Logs.rev
    val clip = LocalClipboardManager.current
    var openId by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf("") }
    var maxText by remember { mutableStateOf(Logs.max().toString()) }
    fun copy(what: String, t: String) { clip.setText(androidx.compose.ui.text.AnnotatedString(t)); copied = what }
    val kinds = mapOf("chat" to "채팅", "image" to "그림", "error" to "오류")
    Column(Modifier.fillMaxSize()) {
        Header("요청 로그", back = true, onClick = onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
                SwitchRow("로그 기록", "AI에 보낸 요청과 받은 응답을 남겨요. 그림 데이터는 줄여서 적어요.", Logs.enabled()) { Logs.setEnabled(it) }
                Label("보관할 개수")
                Input(maxText, { v -> maxText = v.filter(Char::isDigit).take(3); maxText.toIntOrNull()?.let { Logs.setMax(it) } }, "50")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${Logs.entries().size}개", fontSize = 13.sp, color = K.sub, modifier = Modifier.weight(1f))
                    if (Logs.entries().isNotEmpty()) Btn(if (confirm) "정말 지울까요?" else "모두 지우기") { if (!confirm) confirm = true else { Logs.clear(); confirm = false } }
                }
                Result(if (copied.isNotEmpty()) true else null, if (copied.isNotEmpty()) "$copied 복사했어요" else "")
                Spacer(Modifier.height(8.dp))
                if (Logs.entries().isEmpty()) Hint("아직 기록이 없어요.")
                Logs.entries().forEach { e ->
                    val id = e.optString("id"); val open = openId == id
                    val time = java.text.SimpleDateFormat("MM.dd HH:mm:ss", java.util.Locale.KOREA).format(java.util.Date(e.optLong("at")))
                    val err = e.optString("kind") == "error"
                    Card(onClick = { openId = if (open) null else id }) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(kinds[e.optString("kind")] ?: e.optString("kind"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                    color = if (err) K.danger else K.accent,
                                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (err) Color(0xFFFBE9E7) else K.accentSoft).padding(horizontal = 8.dp, vertical = 3.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(e.optString("model") + " · " + "%.1f초".format(e.optLong("ms") / 1000.0), fontSize = 12.sp, color = K.sub, modifier = Modifier.weight(1f),
                                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Text(time, fontSize = 12.sp, color = K.sub)
                            }
                            Logs.usageLine(e.optJSONObject("usage")).takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 12.sp, color = K.text, modifier = Modifier.padding(top = 6.dp)) }
                            e.optString("error").takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 12.sp, color = K.danger, modifier = Modifier.padding(top = 4.dp)) }
                            if (open) {
                                val req = e.optJSONObject("request"); val res = e.optJSONObject("response")
                                Spacer(Modifier.height(10.dp))
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Btn("전체 복사", filled = true) { copy("요청과 응답을", Logs.full(e)) }
                                    if (req != null) Btn("프롬프트 복사") { copy("프롬프트를", Logs.readable(req)) }
                                    if (res != null) Btn("응답 복사") { copy("응답을", Logs.answer(res)) }
                                    if (req != null) Btn("요청 JSON") { copy("요청 JSON을", req.toString(2)) }
                                    if (res != null) Btn("응답 JSON") { copy("응답 JSON을", res.toString(2)) }
                                }
                                val preview = androidx.compose.runtime.remember(id) { Logs.full(e).take(20000) }
                                androidx.compose.foundation.text.selection.SelectionContainer {
                                    Text(preview, fontSize = 12.sp, lineHeight = 17.sp, color = K.text, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                        modifier = Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(K.panel).padding(10.dp))
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}
