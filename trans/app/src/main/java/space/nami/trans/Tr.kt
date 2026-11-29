package space.nami.trans

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 쯔꾸르 MV/MZ 번역.
 * 게임 폴더(www 또는 data가 든 폴더)를 골라 data 폴더의 json에서 글을 뽑고 → AI로 번역 → 다시 넣음.
 * 원본은 처음 넣을 때 앱 안에 백업 (뽑기·넣기는 늘 백업한 원본 기준이라 몇 번이고 다시 넣을 수 있음).
 */
object Tr {
    lateinit var app: Context
    var rev by mutableIntStateOf(0)
        private set
    fun bump() { rev++ }

    fun init(ctx: Context) { app = ctx.applicationContext }
    private fun root() = File(app.filesDir, "games").also { it.mkdirs() }
    fun dir(id: String) = File(root(), id).also { it.mkdirs() }

    // ---------- games ----------
    fun games(): List<JSONObject> = root().listFiles()?.mapNotNull { d -> runCatching { JSONObject(File(d, "meta.json").readText()) }.getOrNull() }
        ?.sortedByDescending { it.optLong("createdAt") } ?: emptyList()
    fun meta(id: String): JSONObject? = runCatching { JSONObject(File(dir(id), "meta.json").readText()) }.getOrNull()
    fun saveMeta(id: String, m: JSONObject) { File(dir(id), "meta.json").writeText(m.toString()); bump() }
    fun patch(id: String, k: String, v: Any?) { meta(id)?.let { saveMeta(id, it.put(k, v)) } }
    fun delete(id: String) { dir(id).deleteRecursively(); bump() }

    /** 고른 폴더에서 data 폴더 찾기: 그 자체가 data / 안에 data / 안에 www/data. */
    fun dataDir(tree: Uri): DocumentFile? {
        val t = DocumentFile.fromTreeUri(app, tree) ?: return null
        if (t.name.equals("data", true) && t.findFile("System.json") != null) return t
        t.findFile("data")?.takeIf { it.findFile("System.json") != null }?.let { return it }
        return t.findFile("www")?.findFile("data")?.takeIf { it.findFile("System.json") != null }
    }

    fun addGame(tree: Uri): String? {
        runCatching { app.contentResolver.takePersistableUriPermission(tree, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        val data = dataDir(tree) ?: return null
        val title = runCatching { JSONObject(read(data.findFile("System.json")!!)).optString("gameTitle") }.getOrNull().orEmpty()
        val id = "g" + System.currentTimeMillis().toString(36)
        saveMeta(id, JSONObject().put("id", id).put("name", title.ifBlank { DocumentFile.fromTreeUri(app, tree)?.name ?: "게임" })
            .put("tree", tree.toString()).put("createdAt", System.currentTimeMillis()).put("glossary", ""))
        return id
    }

    private fun read(f: DocumentFile) = app.contentResolver.openInputStream(f.uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
    private fun write(f: DocumentFile, text: String) { app.contentResolver.openOutputStream(f.uri, "wt")!!.use { it.write(text.toByteArray(Charsets.UTF_8)) } }

    private val EVENT_FILES = Regex("""^(Map\d+|CommonEvents|Troops)\.json$""")
    private val DB_FILES = listOf("Actors", "Classes", "Items", "Weapons", "Armors", "Skills", "States", "Enemies", "System", "MapInfos")
    private fun wanted(name: String) = EVENT_FILES.matches(name) || name.removeSuffix(".json") in DB_FILES

    /** 원본 백업 (앱 안). 이미 있으면 그대로. */
    private fun backupDir(id: String) = File(dir(id), "backup")
    private fun ensureBackup(id: String, data: DocumentFile) {
        val b = backupDir(id)
        if (b.exists() && (b.list()?.isNotEmpty() == true)) return
        b.mkdirs()
        data.listFiles().filter { it.isFile && wanted(it.name ?: "") }.forEach { f -> File(b, f.name!!).writeText(read(f)) }
    }
    fun hasBackup(id: String) = backupDir(id).list()?.isNotEmpty() == true

    // ---------- 글 뽑기 ----------
    /** 번역 단위: 원문 → 번역 (같은 원문은 하나). kind: 대사 / 선택지 / 이름 / 용어 … */
    class Entry(val src: String, val kind: String, val where: String)

    private fun eventLists(name: String, j: Any): List<JSONArray> {
        val out = mutableListOf<JSONArray>()
        when {
            name.startsWith("Map") -> (j as JSONObject).optJSONArray("events")?.let { ev ->
                for (i in 0 until ev.length()) ev.optJSONObject(i)?.optJSONArray("pages")?.let { ps -> for (k in 0 until ps.length()) ps.optJSONObject(k)?.optJSONArray("list")?.let(out::add) }
            }
            name == "CommonEvents.json" -> (j as JSONArray).let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.optJSONArray("list")?.let(out::add) }
            name == "Troops.json" -> (j as JSONArray).let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.optJSONArray("pages")?.let { ps -> for (k in 0 until ps.length()) ps.optJSONObject(k)?.optJSONArray("list")?.let(out::add) }
            }
        }
        return out
    }

    /** 이벤트 명령 목록에서 번역할 글 (401·405는 이어진 줄을 한 덩어리로). */
    private fun walkList(list: JSONArray, visit: (kind: String, text: String) -> Unit) {
        var i = 0
        while (i < list.length()) {
            val c = list.optJSONObject(i)
            if (c == null) { i++; continue }
            when (val code = c.optInt("code")) {
                401, 405 -> {
                    val lines = mutableListOf<String>()
                    var k = i
                    while (k < list.length() && list.optJSONObject(k)?.optInt("code") == code) { lines.add(list.getJSONObject(k).optJSONArray("parameters")?.optString(0).orEmpty()); k++ }
                    val t = lines.joinToString("\n")
                    if (t.isNotBlank()) visit(if (code == 401) "대사" else "스크롤", t)
                    i = k; continue
                }
                102 -> c.optJSONArray("parameters")?.optJSONArray(0)?.let { a -> for (n in 0 until a.length()) a.optString(n).takeIf { it.isNotBlank() }?.let { visit("선택지", it) } }
                101 -> c.optJSONArray("parameters")?.optString(4)?.takeIf { it.isNotBlank() }?.let { visit("이름창", it) }
            }
            i++
        }
    }

    private val DB_KEYS = listOf("name", "nickname", "profile", "description", "message1", "message2", "message3", "message4")

    private fun dbVisit(name: String, j: Any, visit: (kind: String, text: String) -> Unit) {
        if (name == "System.json") {
            val o = j as JSONObject
            o.optString("gameTitle").takeIf { it.isNotBlank() }?.let { visit("용어", it) }
            o.optJSONObject("terms")?.let { t ->
                listOf("basic", "commands", "params").forEach { k -> t.optJSONArray(k)?.let { a -> for (n in 0 until a.length()) a.optString(n).takeIf { s -> s.isNotBlank() && s != "null" }?.let { visit("용어", it) } } }
                t.optJSONObject("messages")?.let { m -> m.keys().forEach { k -> m.optString(k).takeIf { it.isNotBlank() }?.let { visit("용어", it) } } }
            }
            return
        }
        val a = j as? JSONArray ?: return
        for (n in 0 until a.length()) {
            val o = a.optJSONObject(n) ?: continue
            DB_KEYS.forEach { k -> if (o.has(k)) o.optString(k).takeIf { it.isNotBlank() }?.let { visit(if (k == "name") "이름" else "설명", it) } }
        }
    }

    private fun parse(text: String): Any = text.trim().let { if (it.startsWith("[")) JSONArray(it) else JSONObject(it) }

    /** 원본(백업)에서 글을 뽑아 entries.json에 저장. 기존 번역은 그대로 둠. */
    suspend fun extract(id: String): Int = withContext(Dispatchers.IO) {
        val m = meta(id) ?: return@withContext 0
        val data = dataDir(Uri.parse(m.optString("tree"))) ?: throw IllegalStateException("게임 폴더에 접근할 수 없어요. 폴더를 다시 추가해 주세요.")
        ensureBackup(id, data)
        val seen = LinkedHashMap<String, Entry>()
        backupDir(id).listFiles()?.sortedBy { it.name }?.forEach { f ->
            val j = runCatching { parse(f.readText()) }.getOrNull() ?: return@forEach
            val visit: (String, String) -> Unit = { kind, t -> if (t !in seen) seen[t] = Entry(t, kind, f.name.removeSuffix(".json")) }
            if (EVENT_FILES.matches(f.name)) eventLists(f.name, j).forEach { walkList(it, visit) } else dbVisit(f.name, j, visit)
        }
        val old = translations(id)
        val arr = JSONArray()
        seen.values.forEach { e -> arr.put(JSONObject().put("s", e.src).put("k", e.kind).put("w", e.where).apply { old[e.src]?.let { put("t", it) } }) }
        File(dir(id), "entries.json").writeText(arr.toString())
        patch(id, "total", arr.length())
        countDone(id)
        arr.length()
    }

    fun entries(id: String): JSONArray = runCatching { JSONArray(File(dir(id), "entries.json").readText()) }.getOrNull() ?: JSONArray()
    private fun saveEntries(id: String, a: JSONArray) { File(dir(id), "entries.json").writeText(a.toString()); countDone(id) }
    fun translations(id: String): Map<String, String> {
        val a = entries(id); val out = HashMap<String, String>()
        for (i in 0 until a.length()) a.getJSONObject(i).let { o -> if (o.has("t")) out[o.getString("s")] = o.getString("t") }
        return out
    }
    private fun countDone(id: String) { val a = entries(id); var n = 0; for (i in 0 until a.length()) if (a.getJSONObject(i).has("t")) n++; patch(id, "done", n) }

    fun setTranslation(id: String, src: String, t: String?) {
        val a = entries(id)
        for (i in 0 until a.length()) a.getJSONObject(i).let { o -> if (o.getString("s") == src) { if (t.isNullOrEmpty()) o.remove("t") else o.put("t", t) } }
        saveEntries(id, a)
    }
    fun clearAll(id: String) { val a = entries(id); for (i in 0 until a.length()) a.getJSONObject(i).remove("t"); saveEntries(id, a) }

    // ---------- 번역 ----------
    val progress = mutableStateMapOf<String, String>()   // id → 진행 문구
    val error = mutableStateMapOf<String, String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val jobs = mutableMapOf<String, Job>()
    fun running(id: String) = jobs.containsKey(id)

    /** 고칠 수 있는 번역 지시 (모든 게임 공통). 답 형식(JSON)과 용어집은 앱이 뒤에 붙임. */
    val DEFAULT_PROMPT = """You translate text from an RPG Maker game into natural, fluent Korean (한국어).
Keep the tone and speech style of each character. Translate names consistently.
Rules:
- Keep every RPG Maker control code exactly as is: \C[n] \N[n] \V[n] \P[n] \I[n] \G \{ \} \\ \$ \. \| \! \> \< \^ and any other backslash code or %1 %2 placeholders.
- Keep line breaks. Try to keep the same number of lines; a message box fits about 4 lines.
- Do not add notes, quotes or explanations. Translate everything; do not skip any item."""
    private fun promptFile() = File(app.filesDir, "prompt.txt")
    fun prompt(): String = runCatching { promptFile().readText() }.getOrNull()?.takeIf { it.isNotBlank() } ?: DEFAULT_PROMPT
    fun isDefaultPrompt() = !promptFile().exists()
    fun setPrompt(t: String) { if (t.isBlank() || t.trim() == DEFAULT_PROMPT.trim()) promptFile().delete() else promptFile().writeText(t); bump() }

    /** 앱이 늘 붙이는 답 형식 (못 고침: 이게 없으면 번역을 다시 넣을 수 없음). */
    const val FORMAT = "Input is a JSON array of {\"i\": number, \"t\": source}. Reply with only a JSON array of {\"i\": same number, \"t\": translation}, one for each input item."

    private fun system(m: JSONObject) = buildString {
        append(prompt().trim()).append("\n\n").append(FORMAT).append('\n')
        m.optString("glossary").trim().takeIf { it.isNotEmpty() }?.let { append("\nGlossary (source = translation), always use these:\n").append(it).append('\n') }
    }

    private fun jsonPart(text: String): JSONArray {
        val t = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val a = t.indexOf('['); val b = t.lastIndexOf(']')
        return JSONArray(if (a >= 0 && b > a) t.substring(a, b + 1) else t)
    }

    /** 한 묶음 번역 요청 → (묶음 안 번호 → 번역). 실패하면 예외. */
    private suspend fun ask(m: JSONObject, b: List<String>): Map<Int, String> {
        val input = JSONArray().apply { b.forEachIndexed { i, s -> put(JSONObject().put("i", i).put("t", s)) } }
        val msgs = JSONArray().put(JSONObject().put("role", "user").put("content", input.toString()))
        val reply = Api.turn(system(m), null, msgs, Api.Live(), json = true)
        val text = buildString { for (k in 0 until reply.blocks.length()) reply.blocks.getJSONObject(k).let { if (it.optString("type") == "text") append(it.optString("text")) } }
        val out = jsonPart(text)
        val got = HashMap<Int, String>()
        for (k in 0 until out.length()) out.optJSONObject(k)?.let { o -> o.optString("t").takeIf { it.isNotEmpty() }?.let { got[o.optInt("i", -1)] = it } }
        return got
    }

    /** 번역 저장 (got: 원문 → 번역) + 건너뛴 원문 표시 (skip: 원문 → 이유). */
    private suspend fun store(id: String, got: Map<String, String>, skip: Map<String, String>) = withContext(Dispatchers.IO) {
        val a = entries(id)
        for (k in 0 until a.length()) a.getJSONObject(k).let { o ->
            val src = o.getString("s")
            got[src]?.let { o.put("t", it); o.remove("x") }
            skip[src]?.let { if (!o.has("t")) o.put("x", it) }
        }
        saveEntries(id, a)
    }

    fun skipped(id: String): Int { val a = entries(id); var n = 0; for (i in 0 until a.length()) if (a.getJSONObject(i).let { it.has("x") && !it.has("t") }) n++; return n }

    fun start(id: String, onlyMissing: Boolean = true) {
        if (running(id)) return
        error.remove(id)
        jobs[id] = scope.launch {
            try {
                val m = meta(id) ?: return@launch
                val all = withContext(Dispatchers.IO) { entries(id) }
                val todo = (0 until all.length()).map { all.getJSONObject(it) }.filter { !onlyMissing || !it.has("t") }.map { it.getString("s") }
                var done = 0; var skippedNow = 0; var deadRun = 0
                // 30개 또는 약 6000자씩 묶어서
                val batches = mutableListOf<List<String>>(); var cur = mutableListOf<String>(); var len = 0
                todo.forEach { s -> if (cur.isNotEmpty() && (cur.size >= 30 || len + s.length > 6000)) { batches.add(cur); cur = mutableListOf(); len = 0 }; cur.add(s); len += s.length }
                if (cur.isNotEmpty()) batches.add(cur)

                /** 묶음 번역. 끝까지 실패하면 반으로 쪼개 다시 → 한 줄도 안 되면 건너뜀 표시 (나중에 다시). 번역된 수. */
                suspend fun run(b: List<String>, retries: Int): Int {
                    var last: Exception? = null
                    for (attempt in 0..retries) {
                        try {
                            val got = ask(m, b)
                            val map = HashMap<String, String>(); b.forEachIndexed { i, s -> got[i]?.let { map[s] = it } }
                            val miss = b.filter { it !in map }.associateWith { "답에서 빠짐" }
                            store(id, map, miss); skippedNow += miss.size
                            return map.size
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e
                        } catch (e: Exception) {
                            last = e
                            if (attempt < retries) {
                                progress[id] = "끊겨서 다시 시도 (${attempt + 1}/$retries) · $done / ${todo.size}"
                                kotlinx.coroutines.delay(listOf(5_000L, 15_000L, 30_000L)[attempt.coerceAtMost(2)])
                            }
                        }
                    }
                    if (b.size > 1) { val h = b.size / 2; return run(b.subList(0, h), 1) + run(b.subList(h, b.size), 1) }
                    store(id, emptyMap(), mapOf(b[0] to (last?.message ?: "실패").take(120))); skippedNow++
                    return 0
                }

                for (b in batches) {
                    if (!isActive) break
                    progress[id] = "번역 중 $done / ${todo.size}" + if (skippedNow > 0) " · 건너뜀 $skippedNow" else ""
                    TransService.update(app, "${m.optString("name")} · $done / ${todo.size}")
                    val ok = run(b, 3)
                    // 연달아 3묶음이 통째로 실패하면 (키·연결 문제 등) 멈춤
                    deadRun = if (ok == 0) deadRun + 1 else 0
                    if (deadRun >= 3) throw ApiError("연달아 3묶음이 실패해서 멈췄어요. API 설정이나 연결을 확인해 주세요. 마지막 이유: " + (entries(id).let { a -> (0 until a.length()).map { a.getJSONObject(it) }.lastOrNull { it.has("x") }?.optString("x") } ?: ""))
                    done += b.size
                }
                if (skippedNow > 0) error[id] = "건너뛴 문장 ${skippedNow}개 · '미번역'에서 볼 수 있고, 번역 시작을 다시 누르면 다시 시도해요."
            } catch (e: kotlinx.coroutines.CancellationException) {
            } catch (e: Throwable) {
                error[id] = e.message ?: "번역 실패"
            } finally { progress.remove(id); jobs.remove(id); bump(); if (jobs.isEmpty()) TransService.stop(app) }
        }
    }
    fun stop(id: String) { jobs[id]?.cancel() }

    // ---------- 게임에 넣기 ----------
    private fun splitLike(t: String) = t.replace("\r\n", "\n").split('\n')

    private fun applyList(list: JSONArray, tr: Map<String, String>): JSONArray {
        val out = JSONArray(); var i = 0
        while (i < list.length()) {
            val c = list.optJSONObject(i)
            if (c == null) { out.put(list.get(i)); i++; continue }
            val code = c.optInt("code")
            if (code == 401 || code == 405) {
                val group = mutableListOf<JSONObject>(); var k = i
                while (k < list.length() && list.optJSONObject(k)?.optInt("code") == code) { group.add(list.getJSONObject(k)); k++ }
                val src = group.joinToString("\n") { it.optJSONArray("parameters")?.optString(0).orEmpty() }
                val t = tr[src]
                if (t == null) group.forEach { out.put(it) }
                else splitLike(t).forEach { line -> out.put(JSONObject(group[0].toString()).put("parameters", JSONArray().put(line))) }
                i = k; continue
            }
            if (code == 102) c.optJSONArray("parameters")?.optJSONArray(0)?.let { a -> for (n in 0 until a.length()) tr[a.optString(n)]?.let { a.put(n, it) } }
            if (code == 402) c.optJSONArray("parameters")?.let { p -> tr[p.optString(1)]?.let { p.put(1, it) } }
            if (code == 101) c.optJSONArray("parameters")?.let { p -> if (p.length() > 4) tr[p.optString(4)]?.let { p.put(4, it) } }
            out.put(c); i++
        }
        return out
    }

    private fun applyEvents(name: String, j: Any, tr: Map<String, String>) {
        fun fix(holder: JSONObject) { holder.optJSONArray("list")?.let { holder.put("list", applyList(it, tr)) } }
        when {
            name.startsWith("Map") -> (j as JSONObject).optJSONArray("events")?.let { ev ->
                for (i in 0 until ev.length()) ev.optJSONObject(i)?.optJSONArray("pages")?.let { ps -> for (k in 0 until ps.length()) ps.optJSONObject(k)?.let(::fix) }
            }
            name == "CommonEvents.json" -> (j as JSONArray).let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let(::fix) }
            name == "Troops.json" -> (j as JSONArray).let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.optJSONArray("pages")?.let { ps -> for (k in 0 until ps.length()) ps.optJSONObject(k)?.let(::fix) }
            }
        }
    }

    private fun applyDb(name: String, j: Any, tr: Map<String, String>) {
        if (name == "System.json") {
            val o = j as JSONObject
            tr[o.optString("gameTitle")]?.let { o.put("gameTitle", it) }
            o.optJSONObject("terms")?.let { t ->
                listOf("basic", "commands", "params").forEach { k -> t.optJSONArray(k)?.let { a -> for (n in 0 until a.length()) if (!a.isNull(n)) tr[a.optString(n)]?.let { a.put(n, it) } } }
                t.optJSONObject("messages")?.let { m -> m.keys().asSequence().toList().forEach { k -> tr[m.optString(k)]?.let { m.put(k, it) } } }
            }
            return
        }
        val a = j as? JSONArray ?: return
        for (n in 0 until a.length()) { val o = a.optJSONObject(n) ?: continue; DB_KEYS.forEach { k -> if (o.has(k)) tr[o.optString(k)]?.let { o.put(k, it) } } }
    }

    /** 백업한 원본 + 번역 → 게임 data 폴더에 씀. 바뀐 파일 수. */
    suspend fun applyToGame(id: String): Int = withContext(Dispatchers.IO) {
        val m = meta(id) ?: return@withContext 0
        val data = dataDir(Uri.parse(m.optString("tree"))) ?: throw IllegalStateException("게임 폴더에 접근할 수 없어요.")
        ensureBackup(id, data)
        val tr = translations(id)
        var n = 0
        backupDir(id).listFiles()?.forEach { f ->
            val j = runCatching { parse(f.readText()) }.getOrNull() ?: return@forEach
            if (EVENT_FILES.matches(f.name)) applyEvents(f.name, j, tr) else applyDb(f.name, j, tr)
            val target = data.findFile(f.name) ?: return@forEach
            write(target, j.toString()); n++
        }
        patch(id, "appliedAt", System.currentTimeMillis())
        n
    }

    /** 게임 data 폴더를 백업한 원본으로 되돌림. */
    suspend fun restore(id: String): Int = withContext(Dispatchers.IO) {
        val m = meta(id) ?: return@withContext 0
        val data = dataDir(Uri.parse(m.optString("tree"))) ?: throw IllegalStateException("게임 폴더에 접근할 수 없어요.")
        var n = 0
        backupDir(id).listFiles()?.forEach { f -> data.findFile(f.name)?.let { write(it, f.readText()); n++ } }
        patch(id, "appliedAt", null)
        n
    }
}
