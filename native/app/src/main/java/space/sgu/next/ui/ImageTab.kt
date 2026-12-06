package space.sgu.next.ui

import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.automirrored.outlined.ArrowBack

import androidx.compose.material.icons.outlined.Check

import androidx.compose.material.icons.outlined.Close

import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import space.sgu.next.data.CharIcons
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import space.sgu.next.data.CardIO
import space.sgu.next.data.CharacterStore
import space.sgu.next.data.GenRun
import space.sgu.next.data.ImageGenStore
import space.sgu.next.data.NaiModels
import space.sgu.next.data.SettingsStore
import space.sgu.next.data.Thumbs
import space.sgu.next.data.arr
import space.sgu.next.data.b
import space.sgu.next.data.d
import space.sgu.next.data.o
import space.sgu.next.data.s
import space.sgu.next.data.sOrNull
import space.sgu.next.data.str
import space.sgu.next.data.with
import java.io.File

val imageTabs = listOf("에셋 관리", "그림체 설정", "캐릭터 설정", "프리셋 템플릿")

/** Image tab: one row of four tabs (no nested "이미지 생성" level). No inner swiping — the editor pager swipes. */
/** One image sub tab as a page of the editor's flat pager; the sub tab row slides along with its page. */
@Composable
fun ImageSubPage(cid: String, sub: Int, onSelect: (Int) -> Unit, openField: (String) -> Unit, openPreset: (String) -> Unit, openRoute: (String) -> Unit = {}, showTabs: Boolean = true) {
    Column(Modifier.fillMaxSize()) {
        if (showTabs) PillTabs(imageTabs, sub, onSelect)
        Box(Modifier.weight(1f)) {
            when (sub) {
                0 -> ImageDataTab(cid)
                1 -> StyleTab(cid, openField)
                2 -> GenCharacterTab(cid, openField)
                else -> TemplateTab(cid, openPreset, openRoute)
            }
        }
    }
}

/** Generated/asset image, downsampled + cached. */
@Composable
fun FileImage(file: File?, modifier: Modifier = Modifier, maxPx: Int = 512) {
    val key = file?.let { it.path + ":" + it.lastModified() + ":" + it.length() }
    val bmp by produceState<ImageBitmap?>(null, key) {
        value = if (file == null) null else withContext(Dispatchers.IO) { Thumbs.load(file, key!!, maxPx) }
    }
    val b = bmp
    if (b != null) Image(b, null, contentScale = ContentScale.Crop, modifier = modifier)
    else Box(modifier.background(Sgu.Bubble), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Image, null, tint = Sgu.Sub.copy(alpha = 0.5f)) }
}

// ---------- 이미지 데이터 ----------

@Composable
private fun ImageDataTab(cid: String) {
    val card = remember(cid, CharacterStore.version) { CharacterStore.readCard(cid) }
    val assets = CardIO.assets(card)
    val x = File(CharacterStore.dir(cid), "x")
    val groups = listOf("emotion" to "감정 이미지", "x-risu-asset" to "추가 에셋")
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        groups.forEach { (type, label) ->
            val list = assets.filter { CardIO.str(it, "type") == type }
            item(key = type) { AssetSection(cid, type, label, list, x) }
        }
        item { Hint("프리셋 템플릿에서 체크한 이미지가 여기(감정·추가 에셋)에 이미지 이름(2장째부터 .2, .3 …)으로 들어가요. 파일을 직접 추가할 수도 있어요(RisuAI 에셋 형식).") }
    }
}

/** 감정 이미지 / 추가 에셋: 보기 + 직접 추가 · 이름 바꾸기 · 삭제 (원본에 없던 기능, 사용자 요청). */
@Composable
private fun AssetSection(cid: String, type: String, label: String, list: List<JsonObject>, x: File) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<JsonObject?>(null) }
    var renaming by remember { mutableStateOf<JsonObject?>(null) }
    var removing by remember { mutableStateOf<JsonObject?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) { busy = true; scope.launch {
            val added = withContext(Dispatchers.IO) { space.sgu.next.data.Assets.place(ctx, cid, type, uris) }
            space.sgu.next.data.Assets.append(cid, added)
            busy = false
            Toast.makeText(ctx, "${added.size}개 추가했어요", Toast.LENGTH_SHORT).show()
        } }
    }
    LineCard {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$label ${list.size}개", style = MaterialTheme.typography.bodySmall, color = Sgu.Sub, modifier = Modifier.weight(1f))
                if (list.any { CardIO.str(it, "name").endsWith(".1") }) {
                    PillChip(".1 떼기", false) {
                        val n = space.sgu.next.data.Assets.stripDotOne(cid, type)
                        Toast.makeText(ctx, if (n > 0) "${n}개 이름에서 .1을 뗐어요" else "뗄 수 있는 이름이 없어요(같은 이름이 이미 있어요)", Toast.LENGTH_SHORT).show()
                    }
                    Spacer(Modifier.width(6.dp))
                }
                PillChip(if (busy) "추가 중…" else "추가", false, Icons.Outlined.Add) {
                    if (!busy) picker.launch(if (type == "emotion") arrayOf("image/*") else arrayOf("image/*", "audio/*", "video/*"))
                }
            }
            if (list.isEmpty()) Text("없음", style = MaterialTheme.typography.bodyMedium, color = Sgu.Sub.copy(alpha = 0.7f))
            else LazyRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list.take(200)) { a ->
                    Column(Modifier.width(76.dp).clip(RoundedCornerShape(14.dp)).clickable { chosen = a }) {
                        FileImage(CardIO.assetFile(x, CardIO.str(a, "uri")), Modifier.size(76.dp).clip(RoundedCornerShape(14.dp)), 256)
                        Text(CardIO.str(a, "name"), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    chosen?.let { a ->
        AlertDialog(onDismissRequest = { chosen = null }, containerColor = Sgu.Card,
            title = { Text(CardIO.str(a, "name").ifBlank { "에셋" }) },
            text = { Text("${CardIO.str(a, "ext").uppercase()} · ${CardIO.str(a, "uri").removePrefix("embeded://")}", style = MaterialTheme.typography.bodySmall, color = Sgu.Sub) },
            confirmButton = { TextButton(onClick = { chosen = null; renaming = a }) { Text("이름 바꾸기", color = Sgu.Ink) } },
            dismissButton = { TextButton(onClick = { chosen = null; removing = a }) { Text("삭제", color = Sgu.Danger) } })
    }
    renaming?.let { a ->
        NameDialog("이름 바꾸기", CardIO.str(a, "name"), "에셋 이름", onDismiss = { renaming = null }) { space.sgu.next.data.Assets.rename(cid, CardIO.str(a, "uri"), it) }
    }
    removing?.let { a ->
        ConfirmDialog("에셋 삭제", "'${CardIO.str(a, "name")}'을(를) 봇에서 지웁니다.", "삭제",
            onConfirm = { space.sgu.next.data.Assets.remove(cid, CardIO.str(a, "uri")) }, onDismiss = { removing = null })
    }
}

/** 캐릭터 아이콘 (캐릭터 탭 맨 위): 대표 이미지 + [선택]으로 전체 아이콘 보기, 이미지 첨부 · 에셋 관리. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IconSection(cid: String, onAssets: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val icons = remember(cid, CharacterStore.version) { CharIcons.list(cid) }
    var gallery by remember(cid) { mutableStateOf(false) }
    var sel by remember(cid) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    val save = rememberSaver("image/png")
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) { busy = true; scope.launch {
            val n = withContext(Dispatchers.IO) { CharIcons.attach(ctx, cid, uris) }
            busy = false
            Toast.makeText(ctx, "${n}장 첨부했어요", Toast.LENGTH_SHORT).show()
        } }
    }
    val main = icons.firstOrNull { it.main } ?: icons.firstOrNull()
    val chosen = icons.firstOrNull { it.id == sel }
    LineCard {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("캐릭터 아이콘", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (icons.isNotEmpty()) Text("${icons.size}장", style = MaterialTheme.typography.bodySmall, color = Sgu.Sub)
                IconButton(onClick = { gallery = true }, enabled = icons.isNotEmpty()) { Icon(Icons.Outlined.PhotoLibrary, "선택", tint = if (icons.isNotEmpty()) Sgu.Ink else Sgu.Sub) }
            }
            if (main == null) Text("아이콘이 없어요", style = MaterialTheme.typography.bodySmall, color = Sgu.Sub, modifier = Modifier.padding(top = 4.dp))
            else Box(Modifier.padding(top = 6.dp).width(92.dp).aspectRatio(0.75f).clip(RoundedCornerShape(14.dp))
                .border(2.dp, Sgu.Ink, RoundedCornerShape(14.dp)).clickable { gallery = true }) {
                FileImage(main.file, Modifier.fillMaxSize(), 384)
                Text("대표", color = Color.White, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.align(Alignment.TopStart).padding(5.dp).clip(RoundedCornerShape(6.dp)).background(Sgu.Ink).padding(horizontal = 6.dp, vertical = 1.dp))
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LineButton(if (busy) "첨부하는 중…" else "이미지 첨부", onClick = { if (!busy) picker.launch("image/*") }, icon = Icons.Outlined.AddPhotoAlternate)
                LineButton("에셋 관리", onClick = onAssets, icon = Icons.Outlined.PhotoLibrary)
            }
        }
    }
    if (gallery) AlertDialog(
        onDismissRequest = { gallery = false; sel = null }, containerColor = Sgu.Bg,
        title = { Text("아이콘 ${icons.size}장") },
        text = {
            Column {
                FlowRow(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    icons.forEach { ic ->
                        val on = ic.id == sel
                        Box(Modifier.width(78.dp).aspectRatio(0.75f).clip(RoundedCornerShape(12.dp))
                            .border(if (on || ic.main) 2.dp else 1.dp, if (on) Sgu.Accent else if (ic.main) Sgu.Ink else Sgu.Line, RoundedCornerShape(12.dp))
                            .clickable { sel = if (on) null else ic.id }) {
                            FileImage(ic.file, Modifier.fillMaxSize(), 320)
                            if (ic.main) Text("대표", color = Color.White, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.align(Alignment.TopStart).padding(4.dp).clip(RoundedCornerShape(6.dp)).background(Sgu.Ink).padding(horizontal = 5.dp, vertical = 1.dp))
                        }
                    }
                }
                if (chosen != null) FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!chosen.main) PillChip("대표로 지정", false, icon = Icons.Filled.Star) { CharIcons.setMain(cid, chosen.id); sel = null }
                    PillChip("저장", false) {
                        val name = (CharacterStore.items.firstOrNull { it.id == cid }?.name ?: "icon").replace(Regex("[\\\\/:*?\"<>|]"), "_")
                        save("${name}_icon.${chosen.file.extension.ifBlank { "png" }}") { o -> chosen.file.inputStream().use { it.copyTo(o) } }
                    }
                    PillChip("삭제", false) { removing = true }
                }
            }
        },
        confirmButton = { TextButton(onClick = { gallery = false; sel = null }) { Text("닫기", color = Sgu.Ink) } },
    )
    if (removing && chosen != null) ConfirmDialog("아이콘 삭제", if (chosen.main) "대표 이미지를 지울까요? 다른 아이콘이 있으면 첫 번째가 대표가 돼요." else "이 아이콘을 지울까요?", "삭제",
        onConfirm = { CharIcons.remove(cid, chosen.id); sel = null }, onDismiss = { removing = false })
}

// ---------- 그림체 설정 ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StyleTab(cid: String, openField: (String) -> Unit) {
    val g = remember(cid, ImageGenStore.version) { ImageGenStore.load(cid) }
    val style = g.o("style")
    val providers = SettingsStore.providers.filter { it.s("format") == "novelai-image" }
    val current = ImageGenStore.provider(g)
    val medium = style.s("model") == NaiModels.V5_MEDIUM
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 40.dp)) {
        FieldLabel("이미지 모델 설정")
        if (providers.isEmpty()) {
            LineCard { Text("이미지 생성에는 NovelAI(image) 프로바이더와 Persistent API Token이 필요합니다. 설정 › 프로바이더에서 추가하세요.", style = MaterialTheme.typography.bodyMedium) }
        } else if (providers.size > 1) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                providers.forEach { p -> PillChip(p.s("name"), current?.s("id") == p.s("id")) { ImageGenStore.patchStyle(cid, "providerId" to JsonPrimitive(p.s("id"))) } }
            }
        } else Text("프로바이더: ${providers[0].s("name")}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 6.dp))

        FieldLabel("모델")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            NaiModels.list.forEach { (id, label) -> PillChip(label, style.s("model").ifBlank { NaiModels.list[0].first } == id) { ImageGenStore.patchStyle(cid, "model" to JsonPrimitive(id)) } }
        }
        if (medium) Hint("V5 Full Medium은 고정 설정으로 생성돼요: 스텝 14, Euler Ancestral, 네거티브·CFG 리스케일 미사용")

        FieldLabel("샘플러")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            NaiModels.samplers.forEach { (id, label) -> PillChip(label, style.s("sampler") == id) { ImageGenStore.patchStyle(cid, "sampler" to JsonPrimitive(id)) } }
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                FieldLabel("스텝")
                NumberBox("$cid-steps", style.d("steps"), { v -> v?.let { ImageGenStore.patchStyle(cid, "steps" to JsonPrimitive(it.toInt().coerceIn(1, 50))) } }, "28")
            }
            Column(Modifier.weight(1f)) {
                FieldLabel("가이던스")
                NumberBox("$cid-cfg", style.d("guidance"), { v -> v?.let { ImageGenStore.patchStyle(cid, "guidance" to JsonPrimitive(it)) } }, "5")
            }
            Column(Modifier.weight(1f)) {
                FieldLabel("리스케일")
                NumberBox("$cid-rescale", style.d("rescale"), { v -> v?.let { ImageGenStore.patchStyle(cid, "rescale" to JsonPrimitive(it.coerceIn(0.0, 1.0))) } }, "0")
            }
        }
        Hint("스텝 수가 28을 넘으면 구독 등급에 따라 Anlas가 소모될 수 있습니다.")

        FieldLabel("그림체 (기본 프롬프트 / Undesired Content)")
        PromptCard("Art style prompt (그림체 프롬프트)", style.s("prompt"), "예: best quality, masterpiece, soft lighting") { openField("gen:style:prompt") }
        Spacer(Modifier.height(8.dp))
        PromptCard("퀄리티 태그 (공통 프롬프트 맨 끝)", style.s("quality"), "비우면 기본: very aesthetic, masterpiece, no text") { openField("gen:style:quality") }
        Spacer(Modifier.height(8.dp))
        PromptCard("Art style negative (그림체 네거티브)", style.s("negative"), "예: lowres, bad anatomy, text, watermark", disabled = negOff()) { openField("gen:style:negative") }
        StyleLibrarySection(cid)
    }
}

@Composable
internal fun PromptCard(label: String, value: String, placeholder: String = "비어 있음 · 탭하여 편집", disabled: Boolean = false, onClick: () -> Unit) {
    LineCard(onClick = if (disabled) ({}) else onClick) {
        Column(Modifier.alpha(if (disabled) 0.4f else 1f)) {
            Text(label + if (disabled) " · V5M에서는 안 써요" else "", style = MaterialTheme.typography.bodySmall, color = Sgu.Sub)
            Spacer(Modifier.height(4.dp))
            if (value.isBlank()) Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = Sgu.Sub.copy(alpha = 0.7f))
            else Text(value, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ---------- 캐릭터 설정 (blocks + folders) ----------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GenCharacterTab(cid: String, openField: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val g = remember(cid, ImageGenStore.version) { ImageGenStore.load(cid) }
    val chars = g.arr("characters")
    val selId = g.sOrNull("selectedCharacterId")?.takeIf { s -> chars.any { it.s("id") == s } } ?: chars.firstOrNull()?.s("id")
    val c = chars.firstOrNull { it.s("id") == selId }
    var editBlock by remember { mutableStateOf<JsonObject?>(null) }
    var rename by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    // 폴더 안에 있을 때 뒤로 가기 = 폴더 밖으로
    val insideFolder = c != null && c.arr("blocks").any { it.s("type") == "folder" && it.s("id") == openBlockFolder[c.s("id")] }
    androidx.activity.compose.BackHandler(enabled = insideFolder) { c?.let { openBlockFolder.remove(it.s("id")) } }
    val cols = (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp / 118).coerceIn(3, 6)
    var generating by remember { mutableStateOf<Job?>(null) }
    var addedIcon by remember { mutableStateOf<String?>(null) }
    var zoomPreview by remember { mutableStateOf(false) }
    var overwriting by remember { mutableStateOf<String?>(null) }
    overwriting?.let { t -> ImportLookDialog(cid, target = t) { overwriting = null } }

    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item(key = "chars") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    PillTabs(chars.map { (if (ImageGenStore.isPinned(it)) "★ " else "") + it.s("name").ifBlank { "(이름 없음)" } }, chars.indexOfFirst { it.s("id") == selId }.coerceAtLeast(0),
                        { i -> ImageGenStore.update(cid) { it.with("selectedCharacterId" to JsonPrimitive(chars[i].s("id"))) } },
                        contentPadding = PaddingValues(0.dp))
                }
                var addMenu by remember { mutableStateOf(false) }
                var importing by remember { mutableStateOf(false) }
                var savedOpen by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { addMenu = true }) { Icon(Icons.Outlined.Add, "캐릭터 추가") }
                    DropdownMenu(addMenu, onDismissRequest = { addMenu = false }) {
                        DropdownMenuItem(text = { Text("새 캐릭터") }, onClick = { addMenu = false; ImageGenStore.addCharacter(cid) })
                        DropdownMenuItem(text = { Text("저장된 캐릭터") }, onClick = { addMenu = false; savedOpen = true })
                        DropdownMenuItem(text = { Text("다른 봇에서 외형 가져오기") }, onClick = { addMenu = false; importing = true })
                    }
                }
                if (importing) ImportLookDialog(cid) { importing = false }
                if (savedOpen) SavedCharactersDialog(cid) { savedOpen = false }
            }
        }
        if (c == null) {
            item { EmptyPane("캐릭터가 없습니다. 위의 + 버튼으로 만드세요.") }
            return@LazyColumn
        }
        val charId = c.s("id")
        item(key = "head") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.s("name"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                val pinned = ImageGenStore.isPinned(c)
                IconButton(onClick = { ImageGenStore.togglePin(cid, charId) }) {
                    Icon(if (pinned) Icons.Filled.Star else Icons.Outlined.StarBorder, if (pinned) "템플릿 고정 해제" else "템플릿에 고정", tint = if (pinned) Sgu.Accent else Sgu.Sub)
                }
                var charMenu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { charMenu = true }) { Icon(Icons.Outlined.MoreVert, "캐릭터 메뉴") }
                    DropdownMenu(charMenu, { charMenu = false }) {
                        DropdownMenuItem(text = { Text("이름 바꾸기") }, onClick = { charMenu = false; rename = true })
                        DropdownMenuItem(text = { Text("덮어쓰기") }, onClick = { charMenu = false; overwriting = charId })
                        DropdownMenuItem(text = { Text("복사") }, onClick = { charMenu = false; ImageGenStore.duplicateCharacter(cid, charId) })
                        DropdownMenuItem(text = { Text("저장") }, onClick = { charMenu = false; saving = true })
                        DropdownMenuItem(text = { Text("삭제", color = Sgu.Danger) }, onClick = { charMenu = false; confirmDelete = true })
                    }
                }
            }
            if (saving) {
                var nm by remember(charId) { mutableStateOf(c.s("name")) }
                val ctx2 = androidx.compose.ui.platform.LocalContext.current
                AlertDialog(
                    onDismissRequest = { saving = false },
                    title = { Text("캐릭터 저장") },
                    text = { Column {
                        InputBox(nm, { nm = it }, placeholder = "저장할 이름")
                        Text("외형 블록·의상 폴더·크기·자유 프롬프트를 앱에 보관해요. 다른 봇에서 + → 저장된 캐릭터로 불러올 수 있어요. 같은 이름이 있으면 덮어써요.",
                            style = MaterialTheme.typography.bodySmall, color = Sgu.Sub, modifier = Modifier.padding(top = 8.dp))
                    } },
                    confirmButton = { TextButton(onClick = {
                        space.sgu.next.data.SavedCharacters.save(nm, c); saving = false
                        android.widget.Toast.makeText(ctx2, "'${nm.trim().ifBlank { c.s("name") }}'을(를) 저장했어요", android.widget.Toast.LENGTH_SHORT).show()
                    }) { Text("저장", color = Sgu.Ink) } },
                    dismissButton = { TextButton(onClick = { saving = false }) { Text("취소", color = Sgu.Sub) } },
                    containerColor = Sgu.Bg,
                )
            }
            if (space.sgu.next.data.SettingsStore.root.b("showHints")) Text("블록 (위에서 아래 순서로 NovelAI에 전달됩니다)", style = MaterialTheme.typography.bodySmall, color = Sgu.Sub, modifier = Modifier.padding(start = 4.dp))
            if (space.sgu.next.data.SettingsStore.root.b("showHints")) Text("체크한 블록만 아래 '생성'에 들어가요. 블록을 누르면 내용 편집, 폴더를 누르면 폴더 안으로 들어가요. 길게 누르면 이름·종류·폴더 이동·삭제 메뉴가 열려요. 폴더는 의상이에요: 하나만 체크(입기)할 수 있고, 프리셋의 상반신·하반신 자리에 입은 의상의 상의·하의가 들어가요(이름에 '상'·'하'가 든 블록).",
                style = MaterialTheme.typography.bodySmall, color = Sgu.Sub, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
        }
        val blocks = c.arr("blocks")
        val folders = blocks.filter { it.s("type") == "folder" }
        val loose = blocks.filter { it.s("type") != "folder" && !ImageGenStore.isSlot(it) && (it.sOrNull("folderId") == null || folders.none { f -> f.s("id") == it.s("folderId") }) }
        val worn = ImageGenStore.outfit(c)?.s("id")
        fun on(b: JsonObject) = b["free"]?.toString() != "false"
        fun toggle(b: JsonObject) = ImageGenStore.patchBlocks(cid, charId) { l ->
            val i = l.indexOfFirst { it.s("id") == b.s("id") }; if (i >= 0) l[i] = l[i].with("free" to JsonPrimitive(!on(l[i])))
        }
        // 폴더 켜기/끄기 = 안의 블록까지 한꺼번에
        fun toggleFolder(f: JsonObject) = ImageGenStore.patchBlocks(cid, charId) { l ->
            val turnOn = !on(l.firstOrNull { it.s("id") == f.s("id") } ?: f)
            for (j in l.indices) if (l[j].s("id") == f.s("id") || l[j].sOrNull("folderId") == f.s("id")) l[j] = l[j].with("free" to JsonPrimitive(turnOn))
        }
        val inFolder = folders.firstOrNull { it.s("id") == openBlockFolder[charId] }
        if (inFolder == null) {
            // 메인 화면처럼: 블록과 폴더가 같은 크기의 칸. 폴더 칸을 누르면 그 안으로 들어감
            items((loose + folders).chunked(cols), key = { "row-" + it.first().s("id") }) { row ->
                Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { b ->
                        if (b.s("type") == "folder") FolderTile(b, blocks.count { it.sOrNull("folderId") == b.s("id") }, worn == b.s("id"), Modifier.weight(1f),
                            onToggle = { ImageGenStore.setOutfit(cid, charId, b.s("id")) }, onClick = { openBlockFolder[charId] = b.s("id") }, onMenu = { editBlock = b })
                        else BlockTile(b, checked = on(b), enabled = true, modifier = Modifier.weight(1f), onToggle = { toggle(b) }, onClick = { openField("gen:block:$charId:${b.s("id")}") }, onMenu = { editBlock = b },
                            onGirl = if (ImageGenStore.isGenderBlock(b)) ({ g -> ImageGenStore.setGirl(cid, charId, b.s("id"), g) }) else null)
                    }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        } else {
            val f = inFolder
            val kids = blocks.filter { it.sOrNull("folderId") == f.s("id") }
            item(key = "folder-head") {
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { openBlockFolder.remove(charId) }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "폴더 밖으로", tint = Sgu.Ink) }
                    Icon(Icons.Outlined.Folder, null, tint = Sgu.Sub)
                    Text("  ${f.s("name").ifBlank { "폴더" }} · ${kids.size}개", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { ImageGenStore.setOutfit(cid, charId, f.s("id")) }) {
                        Icon(if (worn == f.s("id")) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank, if (worn == f.s("id")) "입은 의상" else "이 의상 입기", tint = Sgu.Ink)
                    }
                    IconButton(onClick = { editBlock = f }) { Icon(Icons.Outlined.MoreVert, "폴더 메뉴", tint = Sgu.Sub) }
                }
            }
            if (kids.isEmpty()) item(key = "folder-empty") { Hint("폴더가 비어 있어요. 아래 '블록 추가'로 여기에 바로 만들거나, 밖의 블록을 길게 눌러 이 폴더로 옮기세요.") }
            items(kids.chunked(cols), key = { "row-" + it.first().s("id") }) { row ->
                Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { b -> BlockTile(b, checked = worn == f.s("id"), enabled = true, modifier = Modifier.weight(1f), onToggle = { ImageGenStore.setOutfit(cid, charId, f.s("id")) }, onClick = { openField("gen:block:$charId:${b.s("id")}") }, onMenu = { editBlock = b }) }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        item(key = "add") {
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LineButton("블록 추가", onClick = { ImageGenStore.patchBlocks(cid, charId) { it.add(ImageGenStore.block("새 블록", "prompt", inFolder?.s("id"))) } }, icon = Icons.Outlined.Add)
                if (inFolder == null) LineButton("폴더 추가", onClick = { ImageGenStore.patchBlocks(cid, charId) { it.add(ImageGenStore.block("새 폴더", "folder")) } }, icon = Icons.Outlined.CreateNewFolder)
            }
        }
        item(key = "size") {
            FieldLabel("생성 규격 (자유 프롬프트)")
            SizePicker(c.o("size")) { sz -> ImageGenStore.patchCharacter(cid, charId) { it.with("size" to sz) } }
        }
        item(key = "free") {
            FieldLabel("자유 프롬프트 (테스트·아이콘용, 템플릿에는 반영되지 않아요)")
            PromptCard("자유 프롬프트 (캐릭터 프롬프트 맨 뒤에 추가)", c.s("freePrompt")) { openField("gen:free:$charId:freePrompt") }
            Spacer(Modifier.height(8.dp))
            PromptCard("자유 네거티브 (Undesired Content 맨 뒤에 추가)", c.s("freeNegative"), disabled = negOff()) { openField("gen:free:$charId:freeNegative") }
            Spacer(Modifier.height(10.dp))
            val preview = g.sOrNull("preview")?.let { ImageGenStore.imageFile(cid, it) }?.takeIf { it.exists() }
            if (preview != null) {
                FileImage(preview, Modifier.fillMaxWidth().aspectRatio(0.7f).clip(RoundedCornerShape(20.dp)).clickable { zoomPreview = true }, 1024)
                Spacer(Modifier.height(8.dp))
                val added = addedIcon == preview.name
                LineButton(if (added) "추가됨 ✓" else "아이콘으로 추가", onClick = {
                    if (!added) {
                        val main = ImageGenStore.addAsIcon(cid, preview, c.s("name"))
                        addedIcon = preview.name
                        Toast.makeText(ctx, if (main) "캐릭터 아이콘(대표 이미지)으로 지정했어요" else "아이콘 에셋으로 추가했어요", Toast.LENGTH_SHORT).show()
                    }
                }, icon = Icons.Outlined.Image)
                Hint("아이콘이 없으면 대표 이미지로 지정됩니다.")
                if (zoomPreview) ZoomDialog(preview) { zoomPreview = false }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SeedButton(cid)
            InkButton(if (generating != null) "생성 중… (탭하면 중지)" else "생성", icon = Icons.Filled.AutoAwesome, modifier = Modifier.weight(1f), onClick = {
                generating?.let { it.cancel(); generating = null; return@InkButton }
                generating = scope.launch {
                    runCatching { ImageGenStore.generateForCharacter(cid, charId) }
                        .onFailure { if (it !is kotlinx.coroutines.CancellationException) Toast.makeText(ctx, it.message ?: "실패", Toast.LENGTH_LONG).show() }
                    generating = null
                }
            })
            }
        }
    }

    editBlock?.let { b -> BlockDialog(cid, c?.s("id") ?: "", b, c?.arr("blocks")?.filter { it.s("type") == "folder" } ?: emptyList()) { editBlock = null } }
    if (rename && c != null) {
        var name by remember { mutableStateOf(c.s("name")) }
        AlertDialog(
            onDismissRequest = { rename = false }, title = { Text("캐릭터 이름") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, shape = RoundedCornerShape(14.dp)) },
            confirmButton = { TextButton(onClick = { ImageGenStore.patchCharacter(cid, c.s("id")) { it.with("name" to JsonPrimitive(name)) }; rename = false }) { Text("저장", color = Sgu.Ink) } },
            dismissButton = { TextButton(onClick = { rename = false }) { Text("취소", color = Sgu.Sub) } }, containerColor = Sgu.Card,
        )
    }
    if (confirmDelete && c != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false }, title = { Text("캐릭터 삭제") },
            text = { Text("이 캐릭터와, 템플릿에서의 사용 항목이 삭제됩니다.") },
            confirmButton = { TextButton(onClick = { ImageGenStore.removeCharacter(cid, c.s("id")); confirmDelete = false }) { Text("삭제", color = Sgu.Danger) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("취소", color = Sgu.Sub) } }, containerColor = Sgu.Card,
        )
    }
}

/** 캐릭터 설정 탭에서 지금 들어가 있는 블록 폴더 (이미지 캐릭터 id → 폴더 id). 블록 편집에 다녀와도 유지. */
private val openBlockFolder = mutableStateMapOf<String, String>()

/** 폴더 칸: 블록 칸과 같은 크기. 탭 = 폴더 안으로, 길게 = 메뉴, 체크 = 안의 블록까지 한꺼번에 켜고 끔. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun FolderTile(f: JsonObject, count: Int, checked: Boolean, modifier: Modifier = Modifier, onToggle: () -> Unit, onClick: () -> Unit, onMenu: () -> Unit) {
    Column(
        modifier.heightIn(min = 56.dp).fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(Sgu.Bubble)
            .combinedClickable(onClick = onClick, onLongClick = onMenu).padding(start = 2.dp, end = 8.dp, bottom = 7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onToggle, modifier = Modifier.size(30.dp)) {
                Icon(if (checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank, if (checked) "폴더 켜짐" else "폴더 꺼짐", tint = Sgu.Ink, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.weight(1f))
            Icon(Icons.Outlined.Folder, null, tint = Sgu.Sub, modifier = Modifier.size(18.dp))
            Text(" $count", style = MaterialTheme.typography.bodySmall, color = Sgu.Sub)
        }
        Text(f.s("name").ifBlank { "폴더" }, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = Sgu.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp).alpha(if (checked) 1f else 0.45f))
    }
}

/** 그림체 모델이 V5M이면 네거티브는 안 씀 → 네거티브 칸·블록은 회색으로 잠금(적힌 내용은 그대로 둠). */
internal fun negOff(): Boolean = space.sgu.next.data.GenOps.noNegatives(null)

/** 네모 칸: 체크박스 + 이름만. 탭 = 내용 편집, 길게 = 메뉴. 네거티브 블록은 이름이 붉은 갈색. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun BlockTile(b: JsonObject, checked: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onToggle: () -> Unit, onClick: () -> Unit, onMenu: () -> Unit, onGirl: ((Boolean) -> Unit)? = null) {
    val negative = b.s("type") == "negative"
    val locked = negative && negOff()
    val active = checked && enabled && !locked
    Column(
        modifier.heightIn(min = 56.dp).fillMaxHeight().alpha(if (locked) 0.4f else 1f).clip(RoundedCornerShape(16.dp)).background(if (negative) Sgu.AccentSoft.copy(alpha = 0.45f) else Sgu.Card).border(1.dp, Sgu.Line, RoundedCornerShape(16.dp))
            .combinedClickable(onClick = { if (!locked) onClick() }, onLongClick = onMenu).padding(start = 2.dp, end = 8.dp, bottom = 7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (!locked) onToggle() }, enabled = !locked, modifier = Modifier.size(30.dp)) {
                Icon(if (checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank, if (checked) "켜짐" else "꺼짐",
                    tint = if (enabled) Sgu.Ink else Sgu.Sub.copy(alpha = 0.5f), modifier = Modifier.size(20.dp))
            }
            if (onGirl != null) {
                val girl = ImageGenStore.isGirl(b)
                Spacer(Modifier.weight(1f))
                // girl 스위치: 켜면 girl, 끄면 boy
                Text(if (girl) "girl" else "boy", style = MaterialTheme.typography.labelMedium, color = if (girl) Sgu.Ink else Sgu.Sub,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (girl) Sgu.AccentSoft else Sgu.Line.copy(alpha = 0.5f))
                        .clickable { onGirl(!girl) }.padding(horizontal = 10.dp, vertical = 4.dp))
            }
        }
        Text(b.s("name").ifBlank { "(이름 없음)" }, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = if (negative) Color(0xFF8A3B22) else Sgu.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp).alpha(if (active) 1f else 0.45f))
    }
}

/** Block / folder options: name, type, keep, move up/down, folder, delete. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BlockDialog(cid: String, charId: String, b0: JsonObject, folders: List<JsonObject>, onDismiss: () -> Unit) {
    val id = b0.s("id")
    // 저장소의 최신 블록을 읽어서 고른 값(종류·폴더·보존)이 바로 보이게
    val b = remember(ImageGenStore.version) { ImageGenStore.character(ImageGenStore.load(cid), charId)?.arr("blocks")?.firstOrNull { it.s("id") == id } } ?: b0
    val isFolder = b.s("type") == "folder"
    val base = remember(ImageGenStore.version) { ImageGenStore.character(ImageGenStore.load(cid), charId)?.arr("blocks")?.let { ImageGenStore.isBase(it, b) } ?: false }
    var name by remember(id) { mutableStateOf(b.s("name")) }
    var folderDel by remember(id) { mutableStateOf(false) }
    if (folderDel) {
        val kids = remember(id) { ImageGenStore.character(ImageGenStore.load(cid), charId)?.arr("blocks")?.count { it.sOrNull("folderId") == id } ?: 0 }
        AlertDialog(
            onDismissRequest = { folderDel = false },
            title = { Text("'${b.s("name")}'을(를) 정말 삭제할까요?") },
            text = { Text("안의 블록 ${kids}개도 함께 지워지고, 프리셋에서 켜 둔 것도 빠져요.") },
            confirmButton = { TextButton(onClick = { folderDel = false; ImageGenStore.deleteFolder(cid, charId, id); onDismiss() }) { Text("삭제", color = Sgu.Danger) } },
            dismissButton = { TextButton(onClick = { folderDel = false }) { Text("취소", color = Sgu.Ink) } },
            containerColor = Sgu.Bg,
        )
        return
    }
    fun patch(vararg pairs: Pair<String, kotlinx.serialization.json.JsonElement>) =
        ImageGenStore.patchBlocks(cid, charId) { l -> val i = l.indexOfFirst { it.s("id") == id }; if (i >= 0) l[i] = l[i].with(*pairs) }
    // 같은 줄(같은 폴더 안 / 폴더끼리)에서만 한 칸 위·아래로
    fun groupOf(x: JsonObject, l: List<JsonObject>): String {
        if (x.s("type") == "folder") return "#folders"
        val f = x.sOrNull("folderId")
        return if (f != null && l.any { it.s("id") == f && it.s("type") == "folder" }) f else "#loose"
    }
    fun move(delta: Int) = ImageGenStore.patchBlocks(cid, charId) { l ->
        val i = l.indexOfFirst { it.s("id") == id }; if (i < 0) return@patchBlocks
        val gname = groupOf(l[i], l)
        var j = i + delta
        while (j in l.indices && groupOf(l[j], l) != gname) j += delta
        if (j in l.indices) { val t = l[i]; l[i] = l[j]; l[j] = t }
    }
    // 폴더로 옮기면 그 폴더의 맨 뒤로
    fun moveToFolder(folderId: String?) = ImageGenStore.patchBlocks(cid, charId) { l ->
        val i = l.indexOfFirst { it.s("id") == id }; if (i < 0) return@patchBlocks
        val item = l.removeAt(i).let { if (folderId == null) JsonObject(it - "folderId") else it.with("folderId" to JsonPrimitive(folderId)) }
        val last = l.indexOfLast { if (folderId == null) it.s("type") != "folder" && it.sOrNull("folderId") == null else it.sOrNull("folderId") == folderId || it.s("id") == folderId }
        l.add(if (last >= 0) last + 1 else l.size, item)
    }
    AlertDialog(
        onDismissRequest = { if (!base) patch("name" to JsonPrimitive(name)); onDismiss() },
        title = { Text(if (isFolder) "폴더 편집" else "블록 편집") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, label = { Text("이름") }, singleLine = true, shape = RoundedCornerShape(14.dp), enabled = !base)
                if (base) Hint(if (isFolder) "기본의상 폴더는 지우거나 이름을 바꿀 수 없어요. 안의 상의·하의 태그만 고칠 수 있어요." else "기본 블록이라 태그만 고칠 수 있어요. 블록을 누르면 태그 편집이 열려요.")
                if (!isFolder && !base) {
                    FieldLabel("종류")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PillChip("프롬프트", b.s("type") == "prompt") { patch("type" to JsonPrimitive("prompt")) }
                        PillChip(if (negOff()) "네거티브 (V5M 안 씀)" else "네거티브", b.s("type") == "negative") { if (!negOff()) patch("type" to JsonPrimitive("negative")) }
                    }
                    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("템플릿에 보존", style = MaterialTheme.typography.bodyLarge)
                            Text("템플릿을 내보낼 때 블록 텍스트도 함께 저장", style = MaterialTheme.typography.bodySmall, color = Sgu.Sub)
                        }
                        SguSwitch(b.b("keep")) { patch("keep" to JsonPrimitive(it)) }
                    }
                    if (folders.isEmpty()) Hint("폴더로 옮기려면 아래 '폴더 추가'로 폴더를 먼저 만들어 주세요.")
                    if (folders.isNotEmpty()) {
                        FieldLabel("폴더로 이동")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PillChip("폴더 없음", b.sOrNull("folderId") == null) { moveToFolder(null) }
                            folders.forEach { f -> PillChip(f.s("name").ifBlank { "폴더" }, b.sOrNull("folderId") == f.s("id"), Icons.Outlined.Folder) { moveToFolder(f.s("id")) } }
                        }
                    }
                }
                FieldLabel("순서")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LineButton("위로", onClick = { move(-1) })
                    LineButton("아래로", onClick = { move(1) })
                }
            }
        },
        confirmButton = { TextButton(onClick = { if (!base) patch("name" to JsonPrimitive(name)); onDismiss() }) { Text("완료", color = Sgu.Ink) } },
        dismissButton = if (base) null else ({
            TextButton(onClick = {
                if (isFolder) folderDel = true
                else { ImageGenStore.patchBlocks(cid, charId) { l -> l.removeAll { it.s("id") == id } }; onDismiss() }
            }) { Text(if (isFolder) "삭제" else "블록 삭제", color = Sgu.Danger) }
        }),
        containerColor = Sgu.Card,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SizePicker(size: JsonObject?, onChange: (JsonObject) -> Unit) {
    val kind = size.s("kind").ifBlank { "portrait" }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        NaiModels.sizes.forEach { (k, v) -> PillChip(v.third, kind == k) { onChange(ImageGenStore.size(k, v.first, v.second)) } }
        PillChip("Custom", kind == "custom") { val (w, h) = ImageGenStore.sizeDims(size); onChange(ImageGenStore.size("custom", w, h)) }
    }
    if (kind == "custom") {
        val (w, h) = ImageGenStore.sizeDims(size)
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                FieldLabel("너비 (64 단위)")
                NumberBox("custom-w", w.toDouble(), { v -> v?.let { onChange(ImageGenStore.size("custom", ImageGenStore.clamp64(it), h)) } })
            }
            Column(Modifier.weight(1f)) {
                FieldLabel("높이 (64 단위)")
                NumberBox("custom-h", h.toDouble(), { v -> v?.let { onChange(ImageGenStore.size("custom", w, ImageGenStore.clamp64(it))) } })
            }
        }
    }
}

// ---------- 이미지 템플릿: preset grid ----------

// ---------- 프리셋 상세 (its own screen, so system back returns to the grid) ----------

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GenPresetPager(cid: String, startId: String, openField: (String) -> Unit, onBack: () -> Unit) {
    val g = remember(cid, ImageGenStore.version) { ImageGenStore.load(cid) }
    val ids = g.arr("presets").map { it.s("id") }
    if (ids.isEmpty()) { LaunchedOnce(onBack); return }
    val pager = androidx.compose.foundation.pager.rememberPagerState(ids.indexOf(startId).coerceAtLeast(0)) { ids.size }
    androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxSize(), key = { ids.getOrElse(it) { "$it" } }, beyondViewportPageCount = 0) { i ->
        GenPresetScreen(cid, ids.getOrElse(i) { "" }, openField, onBack, pos = "${i + 1} / ${ids.size}")
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GenPresetScreen(cid: String, presetId: String, openField: (String) -> Unit, onBack: () -> Unit, pos: String? = null) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val g = remember(cid, ImageGenStore.version) { ImageGenStore.load(cid) }
    val p = ImageGenStore.preset(g, presetId)
    if (p == null) { LaunchedOnce(onBack); return }
    var expanded by remember { mutableStateOf(false) }
    KeepScreenOn(GenRun.running(cid))
    GenRun.error[cid]?.let { e -> androidx.compose.runtime.LaunchedEffect(e) { Toast.makeText(ctx, e, Toast.LENGTH_LONG).show(); GenRun.error.remove(cid) } }
    var showPrompt by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var addChar by remember { mutableStateOf(false) }
    var roleFor by remember { mutableStateOf<String?>(null) }   // 역할변경할 캐릭터 id
    val collapsed = remember { mutableStateMapOf<String, Boolean>() }
    val images = p.arr("images")
    val typeLabel = if (p.s("imageType") == "emotion") "감정" else "추가 에셋"
    fun set(k: String, v: kotlinx.serialization.json.JsonElement) = ImageGenStore.patchPreset(cid, presetId) { it.with(k to v) }

    Scaffold(
        containerColor = Sgu.Bg,
        topBar = {
            SguTopBar(p.s("name").ifBlank { "프리셋" }, listOfNotNull(CharacterStore.items.firstOrNull { it.id == cid }?.name, pos).joinToString(" · ").ifBlank { null }, onBack = onBack, actions = {
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, "프리셋 삭제") }
            })
        },
        bottomBar = {
            // Pinned: generate is always one tap away.
            Row(
                Modifier.fillMaxWidth().background(Sgu.Bg).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                SeedButton(cid)
                val run = GenRun.progress[cid]
                InkButton(if (run != null) "생성 중 ${run.done}/${run.total} (탭하면 중지)" else "이미지 생성", icon = Icons.Filled.AutoAwesome, modifier = Modifier.weight(1f), onClick = {
                    if (run != null) GenRun.stop(cid) else GenRun.run(cid, listOf(presetId), 1)
                })
            }
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // One-line summary that expands.
            item(key = "summary") {
                LineCard(onClick = { expanded = !expanded }) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(listOf(p.s("name").ifBlank { "프리셋" }, typeLabel, ImageGenStore.sizeLabel(p.o("size"))).joinToString(" · "),
                                style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.rotate(if (expanded) 180f else 0f), tint = Sgu.Sub)
                        }
                        AnimatedVisibility(expanded) {
                            Column {
                                FieldLabel("프리셋 이름")
                                InputBox(p.s("name"), { set("name", JsonPrimitive(it)) })
                                FieldLabel("이미지 이름 (업로드될 때의 기본 이름)")
                                InputBox(p.s("imageName"), { set("imageName", JsonPrimitive(it)) }, placeholder = p.s("name"))
                                Hint("1장째는 이미지 이름 그대로, 2장째부터 뒤에 .2, .3 … 이 순서대로 붙습니다.")
                                FieldLabel("이미지 타입")
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    PillChip("추가 에셋", p.s("imageType") != "emotion") { set("imageType", JsonPrimitive("asset")) }
                                    PillChip("감정", p.s("imageType") == "emotion") { set("imageType", JsonPrimitive("emotion")) }
                                }
                                FieldLabel("에셋 규격")
                                SizePicker(p.o("size")) { set("size", it) }
                            }
                        }
                    }
                }
            }
            item(key = "images") { PresetImages(cid, p) }
            // 원본처럼: 캐릭터마다 접히는 카드 + 블록은 알약(칩)으로 켜고 끄기. 블록 내용은 캐릭터 설정 탭에서 만든 태그 블록.
            p.arr("chars").forEachIndexed { idx, pc ->
                val c = ImageGenStore.character(g, pc.s("characterId")) ?: return@forEachIndexed
                val ids = ImageGenStore.blockIds(pc)
                val blocks = c.arr("blocks")
                val folders = blocks.filter { it.s("type") == "folder" }
                val open = collapsed[pc.s("id")] != true
                item(key = "pc-" + pc.s("id")) {
                    LineCard {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { collapsed[pc.s("id")] = open }) {
                                Icon(Icons.Outlined.KeyboardArrowDown, if (open) "접기" else "펼치기", Modifier.rotate(if (open) 0f else -90f), tint = Sgu.Sub)
                                Text("  캐릭터${idx + 1} · ${c.s("name")}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                TextButton(onClick = { roleFor = c.s("id") }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("역할변경", color = Sgu.Ink) }
                                IconButton(onClick = { ImageGenStore.patchPreset(cid, presetId) { pr -> pr.with("chars" to kotlinx.serialization.json.JsonArray(pr.arr("chars").filter { it.s("id") != pc.s("id") })) } }) {
                                    Icon(Icons.Outlined.Close, "이 프리셋에서 빼기", tint = Sgu.Ink)
                                }
                            }
                            AnimatedVisibility(open) {
                                Column {
                                    FieldLabel("블록 지정")
                                    if (blocks.isEmpty()) Hint("캐릭터 설정 탭에서 태그 블록을 먼저 만들어 주세요.")
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        // 의상 폴더는 여기서 고르지 않음: 상반신·하반신(슬롯)을 켜면 캐릭터가 입은 의상이 들어감
                                        val loose = blocks.filter { it.s("type") != "folder" && (it.sOrNull("folderId") == null || folders.none { f -> f.s("id") == it.s("folderId") }) }
                                        val wornName = ImageGenStore.outfit(c)?.s("name")
                                        loose.forEach { b ->
                                            val shown = if (ImageGenStore.isSlot(b)) b.with("name" to kotlinx.serialization.json.JsonPrimitive(b.s("name") + " · " + (wornName ?: "의상 없음"))) else b
                                            BlockChip(shown, b.s("id") in ids, true) { ImageGenStore.toggleBlock(cid, presetId, pc.s("id"), b.s("id")) }
                                        }
                                    }
                                    PositionPicker(cid, p, pc)
                                    FieldLabel("캐릭터 프롬프트 (Character Prompt 맨 아래)")
                                    PromptCard("${c.s("name")} 추가 프롬프트 (이 프리셋에서만)", pc.s("prompt")) { openField("gen:pchar:$presetId:${pc.s("id")}:prompt") }
                                    FieldLabel("캐릭터 네거티브 (Undesired Content 맨 아래)")
                                    PromptCard("${c.s("name")} 추가 네거티브", pc.s("negative"), disabled = negOff()) { openField("gen:pchar:$presetId:${pc.s("id")}:negative") }
                                }
                            }
                        }
                    }
                }
            }
            item(key = "addchar") {
                val missing = g.arr("characters").filter { c -> p.arr("chars").none { it.s("characterId") == c.s("id") } }
                if (missing.isNotEmpty()) LineButton("캐릭터 추가", onClick = { addChar = true }, icon = Icons.Outlined.PersonAdd)
            }
            item(key = "asset") {
                FieldLabel("에셋 프롬프트 (모든 캐릭터 공통, 그림체 프롬프트 뒤에 붙음)")
                PromptCard("에셋 프롬프트", p.s("assetPrompt")) { openField("gen:preset:$presetId:assetPrompt") }
                Spacer(Modifier.height(6.dp))
                PromptCard("에셋 네거티브", p.s("assetNegative"), disabled = negOff()) { openField("gen:preset:$presetId:assetNegative") }
            }
        }
    }

    if (showPrompt) {
        val job = ImageGenStore.jobForPreset(g, p)
        AlertDialog(
            onDismissRequest = { showPrompt = false }, title = { Text("전송될 프롬프트") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("모델 ${NaiModels.label(g.o("style").s("model"))} · ${job.w}×${job.h}", style = MaterialTheme.typography.bodySmall, color = Sgu.Sub)
                    FieldLabel("기본 프롬프트"); Text(job.basePrompt.ifBlank { "(비어 있음)" }, style = MaterialTheme.typography.bodyMedium)
                    FieldLabel("Undesired Content"); Text(job.baseNegative.ifBlank { "(비어 있음)" }, style = MaterialTheme.typography.bodyMedium)
                    job.chars.forEachIndexed { i, c ->
                        FieldLabel("캐릭터 ${i + 1}"); Text(c.prompt.ifBlank { "(비어 있음)" }, style = MaterialTheme.typography.bodyMedium)
                        if (c.negative.isNotBlank()) Text("UC: ${c.negative}", style = MaterialTheme.typography.bodySmall, color = Sgu.Sub)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPrompt = false }) { Text("닫기", color = Sgu.Ink) } }, containerColor = Sgu.Card,
        )
    }
    roleFor?.let { fromId ->
        RoleChangeDialog(cid, fromId, onDismiss = { roleFor = null }) { toId -> ImageGenStore.changeRole(cid, listOf(presetId), fromId, toId) }
    }
    if (addChar) {
        val missing = g.arr("characters").filter { c -> p.arr("chars").none { it.s("characterId") == c.s("id") } }
        AlertDialog(
            onDismissRequest = { addChar = false }, title = { Text("캐릭터 추가") },
            text = {
                Column {
                    missing.forEach { c ->
                        Text(c.s("name"), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                            ImageGenStore.patchPreset(cid, presetId) { pr -> pr.with("chars" to kotlinx.serialization.json.JsonArray(pr.arr("chars") + ImageGenStore.presetChar(c))) }
                            addChar = false
                        }.padding(14.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { addChar = false }) { Text("닫기", color = Sgu.Sub) } }, containerColor = Sgu.Card,
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false }, title = { Text("프리셋 삭제") },
            text = { Text("프리셋과 생성된 이미지, 봇에 반영된 이미지가 삭제됩니다.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; ImageGenStore.removePresetFull(cid, presetId); onBack() }) { Text("삭제", color = Sgu.Danger) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("취소", color = Sgu.Sub) } }, containerColor = Sgu.Card,
        )
    }
}

@Composable
private fun LaunchedOnce(action: () -> Unit) {
    androidx.compose.runtime.LaunchedEffect(Unit) { action() }
}

@Composable
private fun CheckRow(b: JsonObject, checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    val active = checked && enabled
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Sgu.Card).border(1.dp, Sgu.Line, RoundedCornerShape(16.dp))
            .clickable(onClick = onToggle).padding(start = 4.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onToggle) {
            Icon(if (checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank, null, tint = if (enabled) Sgu.Ink else Sgu.Sub.copy(alpha = 0.5f))
        }
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(b.s("name").ifBlank { "(이름 없음)" }, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = if (active) Sgu.Ink else Sgu.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(6.dp))
                if (b.s("type") == "negative") Badge("네거티브", Sgu.AccentSoft, Color(0xFF8A3B22))
                if (b.b("keep")) { Spacer(Modifier.width(4.dp)); Badge("보존", Sgu.Bubble, Sgu.Sub) }
            }
            Text(b.s("text").ifBlank { "비어 있음" }, style = MaterialTheme.typography.bodySmall, color = Sgu.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 프리셋의 블록 알약: 켜짐 = 먹색 ✓ (네거티브 블록은 빨강 + "−"), 꺼짐 = 테두리만. 폴더가 꺼지면 안의 블록은 흐리게. */
@Composable
private fun BlockChip(b: JsonObject, on: Boolean, enabled: Boolean, folder: Boolean = false, onClick: () -> Unit) {
    val neg = b.s("type") == "negative"
    if (neg && negOff()) { Row(Modifier.alpha(0.35f).clip(CircleShape).border(1.dp, Sgu.Line, CircleShape).padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(b.s("name").ifBlank { "블록" } + " − · V5M 안 씀", color = Sgu.Sub, style = MaterialTheme.typography.labelLarge, maxLines = 1) }; return }
    val fill = when { !on -> Color.Transparent; neg -> Sgu.Danger; else -> Sgu.Ink }
    val fg = if (on) Color.White else Sgu.Ink
    Row(
        Modifier.alpha(if (enabled) 1f else 0.4f).clip(CircleShape).background(fill)
            .border(1.dp, if (on) fill else Sgu.Line, CircleShape)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (on) { Icon(Icons.Outlined.Check, null, tint = fg, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)) }
        if (folder) { Icon(Icons.Outlined.Folder, null, tint = fg, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)) }
        Text(b.s("name").ifBlank { if (folder) "폴더" else "블록" } + if (neg) " −" else "", color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}


/** 시드 고정/랜덤 (봇마다, 그림체 설정에 저장). 고정을 누르면 마지막으로 뽑은 그림의 시드로 고정. */
@Composable
fun SeedButton(cid: String) {
    val fixed = remember(cid, ImageGenStore.version) { ImageGenStore.seedFixed(ImageGenStore.load(cid)) }
    LineButton(if (fixed) "시드 고정" else "시드 랜덤", onClick = { ImageGenStore.toggleSeed(cid) },
        icon = if (fixed) Icons.Outlined.Lock else Icons.Outlined.Shuffle)
}

/**
 * "다른 봇에서 외형 가져오기": 봇 고르기 → 그 봇의 이미지 캐릭터 고르기 → 새 캐릭터로 복사.
 * target이 있으면 "외형 덮어쓰기": 이 봇의 다른 캐릭터나 다른 봇의 캐릭터를 골라 target 자리(프리셋 연결 그대로)에 덮어씀.
 */
@Composable
private fun ImportLookDialog(cid: String, target: String? = null, onDismiss: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var bot by remember { mutableStateOf<space.sgu.next.data.CharMeta?>(null) }
    var chosen by remember { mutableStateOf<JsonObject?>(null) }   // 덮어쓰기: 고른 캐릭터 (외형 + 의상 폴더 따로)
    val self = remember { space.sgu.next.data.CharacterStore.items.firstOrNull { it.id == cid } }
    val bots = remember { (if (target != null) listOfNotNull(self) else emptyList()) + space.sgu.next.data.CharacterStore.items.filter { it.id != cid } }
    val tName = target?.let { t -> ImageGenStore.load(cid).arr("characters").firstOrNull { it.s("id") == t }?.s("name") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(bot?.let { "${it.name.ifBlank { "(이름 없음)" }} · 외형 고르기" } ?: if (target != null) "'$tName' 자리에 덮어쓸 외형 · 봇 고르기" else "어느 봇에서 가져올까요?") },
        text = {
            val b = bot
            val rows: List<Pair<String, () -> Unit>> = if (b == null) bots.map { m ->
                val n = ImageGenStore.load(m.id).arr("characters").count { it.s("id") != target }
                (if (m.id == cid) "이 봇  ·  다른 캐릭터 ${n}개" else "${m.name.ifBlank { "(이름 없음)" }}  ·  이미지 캐릭터 ${n}개") to { if (n > 0) bot = m else android.widget.Toast.makeText(ctx, "고를 캐릭터가 없어요", android.widget.Toast.LENGTH_SHORT).show() }
            } else ImageGenStore.load(b.id).arr("characters").filter { it.s("id") != target }.map { c ->
                val blocks = c.arr("blocks").filter { it.s("type") != "folder" }
                "${c.s("name").ifBlank { "(이름 없음)" }}  ·  블록 ${blocks.size}개" to {
                    if (target != null) chosen = c
                    else {
                        val name = ImageGenStore.importCharacter(cid, c, b.name)
                        android.widget.Toast.makeText(ctx, "'$name' 외형을 가져왔어요", android.widget.Toast.LENGTH_SHORT).show()
                        onDismiss()
                    }
                }
            }
            val ch = chosen
            if (ch != null && target != null) {
                val extra = ch.arr("blocks").filter { it.s("type") == "folder" && it.s("name").filterNot { c2 -> c2.isWhitespace() } != "기본의상" }
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                    InkButton("외형 덮어쓰기", {
                        val name = ImageGenStore.overwriteLook(cid, target, ch)
                        android.widget.Toast.makeText(ctx, "'$name' 외형으로 덮어썼어요 (프리셋 연결은 그대로)", android.widget.Toast.LENGTH_SHORT).show()
                        onDismiss()
                    }, Modifier.fillMaxWidth())
                    Text("기본 블록과 기본의상만 덮어써요. 이 캐릭터가 원래 갖고 있던 다른 의상 폴더는 그대로 남아요.", style = MaterialTheme.typography.bodySmall, color = Sgu.Sub, modifier = Modifier.padding(top = 6.dp, bottom = 14.dp))
                    Text("의상 폴더 따로 가져오기", style = MaterialTheme.typography.labelLarge, color = Sgu.Sub, modifier = Modifier.padding(bottom = 6.dp))
                    if (extra.isEmpty()) Text("가져올 다른 의상 폴더가 없어요.", style = MaterialTheme.typography.bodySmall, color = Sgu.Sub)
                    extra.forEach { f ->
                        val n = ch.arr("blocks").count { it.sOrNull("folderId") == f.s("id") }
                        LineButton("+ ${f.s("name")} (${n})", {
                            val fn = ImageGenStore.copyOutfit(cid, target, ch, f.s("id"))
                            android.widget.Toast.makeText(ctx, "'$fn' 의상을 가져왔어요", android.widget.Toast.LENGTH_SHORT).show()
                        }, Modifier.fillMaxWidth().padding(bottom = 6.dp))
                    }
                    Text("같은 이름의 의상 폴더가 있으면 그 안의 블록을 바꿔요. 여러 개 눌러도 돼요.", style = MaterialTheme.typography.bodySmall, color = Sgu.Sub)
                }
            } else Column {
                if (target != null && b == null) Text("블록은 이름으로 맞춰서 내용만 바꿔요. 프리셋에서 켜고 끈 상태는 그대로예요. 맞는 이름이 없는 블록은 새로 추가되고(프리셋에선 꺼짐), 고른 외형에 없는 블록은 지워져요. 다음 화면에서 다른 의상 폴더를 따로 가져올 수 있어요.",
                    style = MaterialTheme.typography.bodySmall, color = Sgu.Sub, modifier = Modifier.padding(bottom = 8.dp))
                if (rows.isEmpty()) Text("가져올 봇이 없어요.", color = Sgu.Sub)
                else LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(rows) { (label, go) ->
                        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().clickable { go() }.padding(vertical = 12.dp))
                    }
                }
            }
        },
        confirmButton = { if (chosen != null) TextButton(onClick = { chosen = null }) { Text("캐릭터 다시 고르기", color = Sgu.Ink) } else if (bot != null) TextButton(onClick = { bot = null }) { Text("봇 다시 고르기", color = Sgu.Ink) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("닫기", color = Sgu.Sub) } },
    )
}


/** + → 저장된 캐릭터: 앱에 보관한 캐릭터를 새 캐릭터로 추가 (덮어쓰기 아님). */
@Composable
private fun SavedCharactersDialog(cid: String, onDismiss: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var rev by remember { mutableStateOf(0) }
    val list = remember(rev) { space.sgu.next.data.SavedCharacters.load(); space.sgu.next.data.SavedCharacters.items.toList() }
    var del by remember { mutableStateOf<JsonObject?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("저장된 캐릭터") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                if (list.isEmpty()) Text("저장된 캐릭터가 없어요. 캐릭터 이름 옆 '저장'으로 보관할 수 있어요.", style = MaterialTheme.typography.bodyMedium, color = Sgu.Sub)
                list.forEach { it2 ->
                    val d = it2.o("data")
                    val gb = d.arr("blocks").firstOrNull { ImageGenStore.isGenderBlock(it) }
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, Sgu.Line, RoundedCornerShape(16.dp))
                        .clickable {
                            val name = ImageGenStore.importCharacter(cid, d ?: JsonObject(emptyMap()), "저장된 캐릭터")
                            android.widget.Toast.makeText(ctx, "'$name'을(를) 추가했어요", android.widget.Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(it2.s("name"), style = MaterialTheme.typography.bodyLarge)
                            Text("블록 ${d.arr("blocks").count { it.s("type") != "folder" }}개 · 의상 ${d.arr("blocks").count { it.s("type") == "folder" }}벌" +
                                (gb?.let { if (ImageGenStore.isGirl(it)) " · girl" else " · boy" } ?: ""), style = MaterialTheme.typography.bodySmall, color = Sgu.Sub)
                        }
                        IconButton(onClick = { del = it2 }) { Icon(Icons.Outlined.Close, "삭제", tint = Sgu.Sub) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기", color = Sgu.Sub) } },
        containerColor = Sgu.Bg,
    )
    del?.let { d ->
        AlertDialog(
            onDismissRequest = { del = null },
            title = { Text("'${d.s("name")}'을(를) 지울까요?") },
            text = { Text("앱에 보관한 캐릭터만 지워요. 이미 추가한 캐릭터는 그대로예요.") },
            confirmButton = { TextButton(onClick = { space.sgu.next.data.SavedCharacters.remove(d.s("id")); del = null; rev++ }) { Text("삭제", color = Sgu.Danger) } },
            dismissButton = { TextButton(onClick = { del = null }) { Text("취소", color = Sgu.Sub) } },
            containerColor = Sgu.Bg,
        )
    }
}


/** 시스템 › 그림체: 앱 전체 그림체 (캐릭터와 무관). ⋮ → 가져오기. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SystemStyleScreen(openField: (String) -> Unit, openRoute: (String) -> Unit, onBack: () -> Unit) {
    val importStyle = rememberStyleImporter { openRoute("styleimport") }
    var menu by remember { mutableStateOf(false) }
    androidx.compose.material3.Scaffold(containerColor = Sgu.Bg, topBar = {
        SguTopBar(title = "그림체", subtitle = "모든 캐릭터에 적용", onBack = onBack, actions = {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "그림체 메뉴") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("가져오기") }, onClick = { menu = false; importStyle() })
                }
            }
        })
    }) { pad -> Box(Modifier.padding(top = pad.calculateTopPadding())) { StyleTab(space.sgu.next.data.ImageGenStore.SYSTEM, openField) } }
}


/** 역할변경: 같은 성별 캐릭터 중에서 고르기. [onPick]은 바뀐 프리셋 수를 돌려줌. */
@Composable
fun RoleChangeDialog(cid: String, fromId: String, onDismiss: () -> Unit, onPick: (String) -> Int) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val g = remember(cid, ImageGenStore.version) { ImageGenStore.load(cid) }
    val from = ImageGenStore.character(g, fromId)
    val list = ImageGenStore.roleCandidates(g, fromId)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("역할변경 · ${from?.s("name").orEmpty()}") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (list.isEmpty()) Text("바꿀 수 있는 캐릭터가 없어요. (${if (ImageGenStore.genderOf(from) == "남") "남캐" else "여캐"} 자리는 같은 성별끼리만 바꿀 수 있어요)", style = MaterialTheme.typography.bodyMedium, color = Sgu.Sub)
                list.forEach { c ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, Sgu.Line, RoundedCornerShape(16.dp))
                        .clickable {
                            val n = onPick(c.s("id"))
                            android.widget.Toast.makeText(ctx, if (n > 0) "'${c.s("name")}'(으)로 바꿨어요" else "바꾸지 못했어요 (이미 그 캐릭터가 들어 있어요)", android.widget.Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(c.s("name"), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        ImageGenStore.genderOf(c)?.let { Text(if (it == "여") "girl" else "boy", style = MaterialTheme.typography.labelMedium, color = Sgu.Sub) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기", color = Sgu.Sub) } },
        containerColor = Sgu.Bg,
    )
}
