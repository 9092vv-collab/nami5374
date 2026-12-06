package space.sgu.next.data

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File

private fun newLibId(p: String) = p + "_" + System.currentTimeMillis().toString(36) + (1000..9999).random().toString(36)

/**
 * Image templates, ported from the original:
 *  - export/import a template file's data (module 907, `{sgu:"gen-template", version:1, data}`)
 *  - switching templates inside one character's imageGen (module 1684: templateId / templateName / templates stash)
 * SGU Next addition: blocks of type "folder" and a block's folderId survive export/import.
 */
object Templates {
    const val KIND = "gen-template"
    const val DEFAULT_NAME = "이미지 템플릿"
    const val DEFAULT_LABEL = "기본 템플릿"
    private lateinit var ctx: Context
    private fun asset(file: String): JsonObject =
        runCatching { CardIO.json.parseToJsonElement(ctx.assets.open(file).bufferedReader().readText()).jsonObject }
            .getOrElse { JsonObject(mapOf("name" to JsonPrimitive(DEFAULT_LABEL), "characters" to JsonArray(emptyList()), "presets" to JsonArray(emptyList()))) }
    /** 원작 SGU 내장 템플릿 (단일 NSFW 63종). */
    val defaultData: JsonObject by lazy { asset("default_template.json") }
    /** SGU 원작 템플릿 4종: id → 파일. "default"는 위의 단일 NSFW. */
    val SGU_BUILTINS = listOf("default" to "default_template.json", "sgu_single_sfw" to "sgu_single_sfw.json", "sgu_multi_sfw" to "sgu_multi_sfw.json", "sgu_multi_nsfw" to "sgu_multi_nsfw.json")
    private val builtinCache = mutableMapOf<String, JsonObject>()
    fun builtin(id: String): JsonObject? = SGU_BUILTINS.firstOrNull { it.first == id }?.let { (k, f) -> builtinCache.getOrPut(k) { if (k == "default") defaultData else asset(f) } }

    fun init(c: Context) { ctx = c }

    /** 템플릿엔 의상 폴더를 기본의상 하나만: 다른 폴더와 그 안 블록은 뺌 (캐릭터마다 입히는 의상은 따로). */
    fun onlyBaseOutfit(blocks: List<JsonObject>): List<JsonObject> {
        fun n(x: JsonObject) = x.s("name").filterNot { it.isWhitespace() }
        val drop = blocks.filter { it.s("type") == "folder" && n(it) != "기본의상" }.map { it.s("id") }.toSet()
        return blocks.filter { it.s("id") !in drop && it.sOrNull("folderId") !in drop }
    }

    fun exportTemplate(g: JsonObject): JsonObject {
        // ★ 고정한 캐릭터만 템플릿 형식으로 (★가 없으면 전부)
        val chars = g.arr("characters").let { all -> all.filter { ImageGenStore.isPinned(it) }.ifEmpty { all } }
        val cMap = chars.mapIndexed { i, c -> c.s("id") to "c${i + 1}" }.toMap()
        val bMap = mutableMapOf<String, String>()
        chars.forEachIndexed { i, c -> onlyBaseOutfit(c.arr("blocks")).forEachIndexed { j, b -> bMap[b.s("id")] = "c${i + 1}b${j + 1}" } }
        return buildJsonObject {
            put("name", JsonPrimitive(g.s("templateName")))
            put("characters", JsonArray(chars.mapIndexed { i, c ->
                // 남캐는 어디서 쓰든 같으니 블록 태그를 늘 함께 저장 (보존 표시가 없어도)
                val male = c.arr("blocks").firstOrNull { ImageGenStore.isGenderBlock(it) }?.let { !ImageGenStore.isGirl(it) } == true
                buildJsonObject {
                    put("id", JsonPrimitive("c${i + 1}")); put("name", JsonPrimitive("character ${i + 1}"))
                    put("size", c.o("size") ?: ImageGenStore.size())
                    put("blocks", JsonArray(onlyBaseOutfit(c.arr("blocks")).mapIndexed { j, b ->
                        buildJsonObject {
                            put("id", JsonPrimitive("c${i + 1}b${j + 1}")); put("name", JsonPrimitive(b.s("name"))); put("type", JsonPrimitive(b.s("type").ifBlank { "prompt" }.let { if (it == "slot") "prompt" else it }))
                            if (b.b("keep") || (male && b.s("type") != "folder")) { put("keep", JsonPrimitive(true)); put("text", JsonPrimitive(b.s("text"))) }
                            b.sOrNull("folderId")?.let { f -> bMap[f]?.let { put("folderId", JsonPrimitive(it)) } }
                        }
                    }))
                }
            }))
            put("presets", JsonArray(g.arr("presets").map { p ->
                buildJsonObject {
                    put("name", JsonPrimitive(p.s("name"))); put("imageName", JsonPrimitive(p.s("imageName"))); put("imageType", JsonPrimitive(p.s("imageType").ifBlank { "asset" }))
                    put("size", p.o("size") ?: ImageGenStore.size())
                    put("assetPrompt", JsonPrimitive(p.s("assetPrompt"))); put("assetNegative", JsonPrimitive(p.s("assetNegative")))
                    put("chars", JsonArray(p.arr("chars").filter { cMap.containsKey(it.s("characterId")) }.map { pc ->
                        buildJsonObject {
                            put("characterId", JsonPrimitive(cMap[pc.s("characterId")]!!))
                            put("blockIds", JsonArray(ImageGenStore.blockIdList(pc).mapNotNull { bMap[it] }.map { JsonPrimitive(it) }))
                            put("prompt", JsonPrimitive(pc.s("prompt"))); put("negative", JsonPrimitive(pc.s("negative")))
                            put("pos", pc.o("pos") ?: buildJsonObject { put("mode", JsonPrimitive("auto")) })
                        }
                    }))
                }
            }))
        }
    }

    /** Returns [g] with the template's characters and presets (new ids), or null if [data] is not a template. */
    fun importTemplate(g: JsonObject, data: JsonObject?): JsonObject? {
        if (data == null || data["presets"] !is JsonArray) return null
        val cMap = mutableMapOf<String, String>()
        val bMap = mutableMapOf<String, String>()
        val chars = data.arr("characters").mapIndexed { i, c ->
            val id = newLibId("gc"); cMap[c.s("id")] = id
            // SGU의 "레퍼런스 이미지"(reference) 블록은 next에 없는 기능이라 뺌
            val blocks = onlyBaseOutfit(c.arr("blocks")).filter { it.s("type") != "reference" }.map { b -> val nid = newLibId("gb"); bMap[b.s("id")] = nid; b to nid }.map { (b, nid) ->
                val keep = b.b("keep")
                buildJsonObject {
                    put("id", JsonPrimitive(nid)); put("name", JsonPrimitive(b.s("name")))
                    put("type", JsonPrimitive(when (b.s("type")) { "negative" -> "negative"; "folder" -> "folder"; else -> "prompt" }))
                    put("text", JsonPrimitive(if (keep) b.s("text") else ""))
                    if (keep) put("keep", JsonPrimitive(true))
                    b.sOrNull("folderId")?.let { f -> bMap[f]?.let { put("folderId", JsonPrimitive(it)) } }
                }
            }
            buildJsonObject {
                put("id", JsonPrimitive(id)); put("name", JsonPrimitive("character ${i + 1}"))
                put("size", c.o("size")?.let { ImageGenStore.normalizeSize(it) } ?: ImageGenStore.size())
                put("freePrompt", JsonPrimitive("")); put("freeNegative", JsonPrimitive(""))
                put("blocks", JsonArray(blocks))
            }
        }
        val presets = data.arr("presets").map { p ->
            val pcs = p.arr("chars").filter { cMap.containsKey(it.s("characterId")) }.map { pc ->
                buildJsonObject {
                    put("id", JsonPrimitive(newLibId("pc"))); put("characterId", JsonPrimitive(cMap[pc.s("characterId")]!!))
                    put("blockIds", JsonArray(((pc["blockIds"] as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { (it as? JsonPrimitive)?.content?.let { k -> bMap[k] } }.map { JsonPrimitive(it) }))
                    put("prompt", JsonPrimitive(pc.s("prompt"))); put("negative", JsonPrimitive(pc.s("negative")))
                    put("pos", ImageGenStore.normalizePos(pc.o("pos")))
                }
            }
            ImageGenStore.newPreset(p.s("name").ifBlank { "가져온 프리셋" }, null).with(
                "imageName" to JsonPrimitive(p.s("imageName")),
                "imageType" to JsonPrimitive(if (p.s("imageType") == "emotion") "emotion" else "asset"),
                "size" to ImageGenStore.normalizeSize(p.o("size")),
                "assetPrompt" to JsonPrimitive(p.s("assetPrompt")), "assetNegative" to JsonPrimitive(p.s("assetNegative")),
                "chars" to JsonArray(ImageGenStore.normalizePositions(pcs)),
            )
        }
        return ImageGenStore.outfitize(g.with(
            "characters" to JsonArray(chars), "selectedCharacterId" to str(chars.firstOrNull()?.s("id")),
            "preview" to JsonNull, "presets" to JsonArray(presets),
        ))
    }

    // ---------- one character's templates (module 1684) ----------

    data class T(val id: String, val name: String, val characters: JsonElement, val selected: JsonElement, val presets: JsonElement) {
        fun json() = buildJsonObject {
            put("id", JsonPrimitive(id)); put("name", JsonPrimitive(name)); put("characters", characters)
            put("selectedCharacterId", selected); put("presets", presets)
        }
    }

    private fun tOf(o: JsonObject) = T(o.s("id"), o.s("name"), o["characters"] ?: JsonArray(emptyList()), o["selectedCharacterId"] ?: JsonNull, o["presets"] ?: JsonArray(emptyList()))

    fun current(g: JsonObject) = T(g.sOrNull("templateId") ?: "current", g.s("templateName").ifBlank { DEFAULT_NAME },
        g["characters"] ?: JsonArray(emptyList()), g["selectedCharacterId"] ?: JsonNull, g["presets"] ?: JsonArray(emptyList()))

    fun stored(g: JsonObject) = g.arr("templates").map { tOf(it) }

    /** Current template first, then the ones stashed in this character. */
    fun all(g: JsonObject): List<Pair<T, Boolean>> = listOf(current(g) to true) + stored(g).map { it to false }

    private fun apply(g: JsonObject, t: T): JsonObject {
        val firstChar = (t.characters as? JsonArray)?.firstOrNull()?.let { (it as JsonObject).s("id") }
        return g.with(
            "templateId" to JsonPrimitive(t.id), "templateName" to JsonPrimitive(t.name), "characters" to t.characters,
            "selectedCharacterId" to (if (t.selected is JsonPrimitive) t.selected else str(firstChar)), "presets" to t.presets, "preview" to JsonNull,
        )
    }

    private fun stashCurrent(g: JsonObject): List<T> = stored(g) + current(g).copy(id = g.sOrNull("templateId") ?: newLibId("tpl"))

    fun switchTo(g: JsonObject, id: String): JsonObject {
        val t = stored(g).firstOrNull { it.id == id } ?: return g
        val rest = stashCurrent(g).filter { it.id != id }
        return apply(g, t).with("templates" to JsonArray(rest.map { it.json() }))
    }

    private fun addImported(g: JsonObject, state: JsonObject, name: String, id: String?): JsonObject {
        val t = T(id ?: newLibId("tpl"), name.trim().ifBlank { DEFAULT_NAME }, state["characters"] ?: JsonArray(emptyList()),
            state["selectedCharacterId"] ?: JsonNull, state["presets"] ?: JsonArray(emptyList()))
        return apply(g, t).with("templates" to JsonArray(stashCurrent(g).map { it.json() }))
    }

    fun rename(g: JsonObject, id: String, name: String): JsonObject {
        val n = name.trim().ifBlank { DEFAULT_NAME }
        return if ((g.sOrNull("templateId") ?: "current") == id) g.with("templateId" to JsonPrimitive(g.sOrNull("templateId") ?: id), "templateName" to JsonPrimitive(n))
        else g.with("templates" to JsonArray(stored(g).map { if (it.id == id) it.copy(name = n).json() else it.json() }))
    }

    /** The whole imageGen as if template [t] were current (used to save/export a template). */
    fun asState(g: JsonObject, t: T) = g.with("characters" to t.characters, "presets" to t.presets, "selectedCharacterId" to t.selected,
        "templateName" to JsonPrimitive(t.name))

    /** Tapping a library template: switch to it (stashed copy if this character used it before, else a fresh import). */
    fun selectLibrary(g: JsonObject, libId: String, name: String, data: JsonObject): JsonObject {
        if ((g.sOrNull("templateId") ?: "current") == libId) return g
        if (stored(g).any { it.id == libId }) return switchTo(g, libId)
        val imported = importTemplate(g, data) ?: return g
        return addImported(g, imported, name, libId)
    }

    /**
     * "캐릭터 설정 가져오기" (asked for by the user): bring the characters of another template into the current one.
     * replace = same position's character gets the source's name and block texts (matched by block name + type, ids kept so
     * presets keep working; unmatched source blocks are added); extra source characters are added. replace = false adds all
     * source characters after the current ones.
     */
    /** [at]: 바꾸기에서 각 source가 원래 템플릿에서 몇 번째였는지 (같은 자리끼리 맞춤). 성별 블록이 다르면 같은 성별 자리로, 없으면 건너뜀. */
    fun importCharacters(g: JsonObject, source: List<JsonObject>, replace: Boolean, at: List<Int>? = null, keepFolders: Set<String> = emptySet()): JsonObject {
        val cur = g.arr("characters").toMutableList()
        fun fresh(c: JsonObject): JsonObject {
            val map = c.arr("blocks").associate { it.s("id") to newLibId("gb") }
            return c.with("id" to JsonPrimitive(newLibId("gc")), "blocks" to JsonArray(c.arr("blocks").map { b ->
                val nb = b.with("id" to JsonPrimitive(map[b.s("id")]!!))
                b.sOrNull("folderId")?.let { f -> map[f]?.let { nb.with("folderId" to JsonPrimitive(it)) } } ?: JsonObject(nb - "folderId")
            }))
        }
        // 의상 폴더: 기본의상 + 따로 고른 폴더([keepFolders])만
        val source = source.map { c ->
            val all = c.arr("blocks")
            val extra = all.filter { it.s("id") in keepFolders || it.sOrNull("folderId") in keepFolders }
            val base = onlyBaseOutfit(all)
            c.with("blocks" to JsonArray(all.filter { it in base || it in extra }))
        }
        if (!replace) return g.with("characters" to JsonArray(cur + source.map { fresh(it) }))
        fun gender(c: JsonObject) = c.arr("blocks").firstOrNull { ImageGenStore.isGenderBlock(it) }?.let { if (ImageGenStore.isGirl(it)) "여" else "남" }
        val usedTargets = mutableSetOf<Int>()
        source.forEachIndexed { k, src ->
            val want = at?.getOrNull(k) ?: k
            val sg = gender(src)
            fun fits(t: Int) = t !in usedTargets && t < cur.size && (sg == null || gender(cur[t]) == null || gender(cur[t]) == sg)
            val i = if (fits(want)) want else cur.indices.firstOrNull { fits(it) && gender(cur[it]) == sg } ?: run {
                if (want >= cur.size) { cur.add(fresh(src)); usedTargets.add(cur.size - 1) }
                return@forEachIndexed
            }
            usedTargets.add(i)
            val target = cur[i]
            val used = mutableSetOf<String>()
            val srcBlocks = src.arr("blocks")
            val idMap = mutableMapOf<String, String>()
            // 같은 폴더(이름) 안의 같은 이름끼리만 맞춤 (교복/상의 ≠ 기본의상/상의)
            fun fname(list: List<JsonObject>, b: JsonObject) = b.sOrNull("folderId")?.let { f -> list.firstOrNull { it.s("id") == f }?.s("name") }.orEmpty().filterNot { it.isWhitespace() }
            val tBlocks = target.arr("blocks")
            val merged = tBlocks.map { b ->
                val m = srcBlocks.firstOrNull { it.s("id") !in used && it.s("name") == b.s("name") && it.s("type") == b.s("type") && fname(srcBlocks, it) == fname(tBlocks, b) }
                if (m == null) b else { used.add(m.s("id")); idMap[m.s("id")] = b.s("id"); b.with("text" to JsonPrimitive(m.s("text"))) }
            }.toMutableList()
            srcBlocks.filter { it.s("id") !in used }.forEach { b -> val nid = newLibId("gb"); idMap[b.s("id")] = nid; merged.add(b.with("id" to JsonPrimitive(nid))) }
            val fixed = merged.map { b ->
                val f = b.sOrNull("folderId") ?: return@map b
                if (merged.any { it.s("id") == f }) b else idMap[f]?.let { b.with("folderId" to JsonPrimitive(it)) } ?: JsonObject(b - "folderId")
            }
            cur[i] = target.with("name" to JsonPrimitive(src.s("name").ifBlank { target.s("name") }), "blocks" to JsonArray(fixed),
                "freePrompt" to JsonPrimitive(src.s("freePrompt")), "freeNegative" to JsonPrimitive(src.s("freeNegative")))
        }
        return g.with("characters" to JsonArray(cur))
    }
}

/** A list of {id,name,data,favorite?} saved under files/settings/<name>.json (zustand stores 905 and 909). */
open class JsonLibrary(private val fileName: String, private val idPrefix: String) {
    val items = mutableStateListOf<JsonObject>()
    protected var loaded = false
    private lateinit var file: File

    open fun init(ctx: Context) {
        file = File(File(ctx.filesDir, "settings").apply { mkdirs() }, fileName)
    }

    open fun defaults(): List<JsonObject> = emptyList()
    open fun fixUp(list: List<JsonObject>): List<JsonObject> = list

    fun load() {
        if (loaded) return
        loaded = true
        val list = runCatching { CardIO.json.parseToJsonElement(file.readText()).jsonObject.arr("items") }.getOrNull() ?: defaults()
        items.clear(); items.addAll(fixUp(list))
        save()
    }

    private fun save() {
        val text = CardIO.json.encodeToString(JsonElement.serializer(), JsonObject(mapOf("items" to JsonArray(items.toList()))))
        CharacterStore.io.launch { file.writeText(text) }
    }

    fun favorite(): JsonObject? { load(); return items.firstOrNull { it.b("favorite") } }

    fun add(name: String, data: JsonObject, id: String = newLibId(idPrefix)): String {
        load()
        if (items.any { it.s("id") == id }) return id
        items.add(JsonObject(mapOf("id" to JsonPrimitive(id), "name" to JsonPrimitive(name.trim().ifBlank { "템플릿" }), "data" to data)))
        save(); return id
    }

    fun rename(id: String, name: String) { edit(id) { it.with("name" to JsonPrimitive(name.trim().ifBlank { it.s("name") })) } }
    fun setData(id: String, data: JsonObject) { edit(id) { it.with("data" to data) } }
    /** 템플릿에 현재 설정 저장: 기본 템플릿이면 버전을 올려서 다른 캐릭터에 '업데이트 있음'으로 보임. 올린 버전(기본 아니면 0). */
    fun saveFrom(id: String, data: JsonObject): Long {
        load()
        val base = items.any { it.s("id") == id && it.b("base") }
        val r = if (base) System.currentTimeMillis() else 0L
        edit(id) { if (base) it.with("data" to data, "rev" to JsonPrimitive(r), "edited" to JsonPrimitive(true)) else it.with("data" to data) }
        return r
    }

    fun toggleFavorite(id: String) {
        load()
        val was = items.firstOrNull { it.s("id") == id }.b("favorite")
        val next = items.map { if (it.s("id") == id && !was) it.with("favorite" to JsonPrimitive(true)) else JsonObject(it - "favorite") }
        items.clear(); items.addAll(next); save()
    }

    fun remove(id: String) { load(); items.removeAll { it.s("id") == id }; save() }

    /** 백업용: 목록 전체. */
    fun exportAll(): JsonArray { load(); return JsonArray(items.toList()) }
    /** 백업 불러오기: 같은 id는 바꾸고 새 건 추가 (★는 백업 쪽을 따름). */
    fun importAll(list: List<JsonObject>) {
        load()
        if (list.isEmpty()) return
        val fav = list.firstOrNull { it.b("favorite") }?.s("id")
        val byId = list.associateBy { it.s("id") }
        val merged = items.map { byId[it.s("id")] ?: it }.toMutableList()
        list.filter { n -> merged.none { it.s("id") == n.s("id") } }.forEach { merged.add(it) }
        val out = if (fav != null) merged.map { if (it.s("id") == fav) it.with("favorite" to JsonPrimitive(true)) else JsonObject(it - "favorite") } else merged
        items.clear(); items.addAll(fixUp(out)); save()
    }

    protected fun patchItem(id: String, f: (JsonObject) -> JsonObject) = edit(id, f)
    private fun edit(id: String, f: (JsonObject) -> JsonObject) {
        load()
        val i = items.indexOfFirst { it.s("id") == id }
        if (i >= 0) { items[i] = f(items[i]); save() }
    }
}

/** settings/image-templates.json — shared by all characters; "default" is the built-in 기본 템플릿. */
object TemplateLibrary : JsonLibrary("image-templates.json", "lib") {
    /** 0.9.51: 기본 = 빈 템플릿(캐릭터 하나, 프리셋 없음), 그리고 원래 내장 템플릿(에셋 프리셋 63종). 새 프로젝트는 ★ 템플릿, 없으면 빈 기본. */
    const val EMPTY_ID = "empty"
    const val EMPTY_LABEL = "기본 템플릿"
    const val FULL_LABEL = "에셋 프리셋 63종"
    val emptyData: JsonObject by lazy { Templates.exportTemplate(ImageGenStore.blankState()).with("name" to JsonPrimitive(EMPTY_LABEL)) }

    override fun defaults() = listOf(JsonObject(mapOf("id" to JsonPrimitive(EMPTY_ID), "name" to JsonPrimitive(EMPTY_LABEL), "data" to emptyData))) +
        Templates.SGU_BUILTINS.mapNotNull { (id, _) -> Templates.builtin(id)?.let { d -> JsonObject(mapOf("id" to JsonPrimitive(id), "name" to JsonPrimitive(d.s("name")), "data" to d)) } }
    private val BUILTIN_IDS get() = Templates.SGU_BUILTINS.map { it.first }.toSet()
    override fun fixUp(list: List<JsonObject>): List<JsonObject> {
        // 내장(SGU 원작 4종)은 늘 앱에 든 최신 데이터로; 예전 이름("기본 템플릿", "에셋 프리셋 63종")은 원작 이름으로
        val l = list.map { raw ->
            // 내장(빈 기본 + SGU 4종)은 처음부터 '저장된 프리셋(기본)'
            val it = if ((raw.s("id") == EMPTY_ID || raw.s("id") in BUILTIN_IDS) && raw["base"] == null) raw.with("base" to JsonPrimitive(true)) else raw
            if (it.b("edited")) return@map it   // 사용자가 고친 기본 템플릿은 앱 데이터로 덮지 않음
            if (it.s("id") == EMPTY_ID) return@map it.with("data" to emptyData.with("name" to JsonPrimitive(it.s("name"))))   // 기본 템플릿도 늘 최신 구성으로
            val d = Templates.builtin(it.s("id")) ?: return@map it
            val name = if (it.s("name") == Templates.DEFAULT_LABEL || it.s("name") == FULL_LABEL) d.s("name") else it.s("name")
            it.with("name" to JsonPrimitive(name), "data" to d.with("name" to JsonPrimitive(name)))
        }
        val have = l.map { it.s("id") }.toSet()
        val missing = defaults().filter { it.s("id") !in have }
        return missing.filter { it.s("id") == EMPTY_ID } + l + missing.filter { it.s("id") != EMPTY_ID }
    }

    // ---------- 저장된 프리셋(기본) · 캐릭터별 목록 · 배치 연동 ----------

    fun isBase(id: String?): Boolean { load(); return items.any { it.s("id") == id && it.b("base") } }
    fun setBase(id: String, on: Boolean) { load(); patchItem(id) { if (on) it.with("base" to JsonPrimitive(true)) else it.with("base" to JsonPrimitive(false)) } }
    /** 새 캐릭터가 처음 쓰는 템플릿 (저장된 프리셋 관리에서 고름). */
    fun setFirst(id: String) { load(); if (favorite()?.s("id") != id) toggleFavorite(id) }

    /** 이 캐릭터 목록에 보일 템플릿: 기본 + 이 캐릭터가 만든 것 + 지금/보관 중인 것. */
    fun visible(cid: String, g: JsonObject): List<JsonObject> {
        load()
        val mine = (listOf(g.sOrNull("templateId") ?: "current") + Templates.stored(g).map { it.id }).toSet()
        return items.filter { it.b("base") || it.s("owner") == cid || it.s("id") in mine }
    }

    /** 이 캐릭터에서 만든 템플릿 (다른 캐릭터 목록엔 안 보임). */
    fun addOwned(cid: String, name: String, data: JsonObject): String { val id = add(name, data); patchItem(id) { it.with("owner" to JsonPrimitive(cid)) }; return id }

    private fun rev(it: JsonObject?) = it?.d("rev")?.toLong() ?: 0L

    /** 지금 쓰는 기본 템플릿이 다른 캐릭터에서 저장돼 새 버전이 있는지. */
    fun hasUpdate(g: JsonObject): Boolean {
        val id = g.sOrNull("templateId") ?: return false
        load()
        val lib = items.firstOrNull { it.s("id") == id && it.b("base") } ?: return false
        return rev(lib) > (g.o("templateRevs")?.d(id)?.toLong() ?: 0L)
    }

    /** 사용자가 직접 누를 때만: 백업을 남기고 최신 기본 템플릿 배치·프리셋을 받음. */
    fun pull(cid: String) {
        ImageGenStore.backupBeforeSync(cid)
        ImageGenStore.update(cid) { refreshBase(it) }
    }

    fun markSeen(cid: String, id: String, r: Long) {
        if (r <= 0) return
        ImageGenStore.update(cid) { it.with("templateRevs" to JsonObject(it.o("templateRevs").orEmptyObj() + (id to JsonPrimitive(r)))) }
    }

    /** 기본 템플릿의 배치·프리셋이 다른 캐릭터에서 바뀌었으면 이 캐릭터에도 반영 (태그·생성 이미지·추가 블록은 유지). */
    fun refreshBase(g: JsonObject): JsonObject {
        val id = g.sOrNull("templateId") ?: return g
        load()
        val lib = items.firstOrNull { it.s("id") == id && it.b("base") } ?: return g
        val r = rev(lib); val seen = g.o("templateRevs")?.d(id)?.toLong() ?: 0L
        if (r <= seen) return g
        val fresh = Templates.importTemplate(g, lib.o("data")) ?: return g
        // ★ 캐릭터가 템플릿 자리와 순서대로 맞도록 앞에 (★ 아닌 작업용 복사본은 뒤에 그대로 남음)
        val own = g.arr("characters").let { all -> all.filter { ImageGenStore.isPinned(it) }.ifEmpty { all }.let { p -> p + all.filter { it !in p } } }
        val folders = own.flatMap { c -> c.arr("blocks").filter { it.s("type") == "folder" }.map { it.s("id") } }.toSet()
        var merged = Templates.importCharacters(fresh, own, true, own.indices.toList(), folders)
        // 생성 이미지는 이름이 같은 프리셋으로 옮김
        val oldByName = g.arr("presets").associateBy { it.s("name") }
        merged = merged.with("presets" to JsonArray(merged.arr("presets").map { p -> oldByName[p.s("name")]?.let { o -> p.with("images" to (o["images"] ?: JsonArray(emptyList()))) } ?: p }))
        return merged.with("templateRevs" to JsonObject(g.o("templateRevs").orEmptyObj() + (id to JsonPrimitive(r))))
    }

    private val pushScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
    private val pushJobs = mutableMapOf<String, kotlinx.coroutines.Job>()

    /** 기본 템플릿을 쓰는 캐릭터가 저장되면 (잠깐 기다렸다가) 배치·프리셋을 기본 템플릿에 올림. */
    fun onProjectSaved(cid: String, g: JsonObject) {
        val id = g.sOrNull("templateId") ?: return
        if (!isBase(id)) return
        pushJobs[cid]?.cancel()
        pushJobs[cid] = pushScope.launch {
            kotlinx.coroutines.delay(1500)
            val cur = ImageGenStore.load(cid)
            if (cur.sOrNull("templateId") != id) return@launch
            val lib = items.firstOrNull { it.s("id") == id } ?: return@launch
            val data = Templates.exportTemplate(cur).with("name" to JsonPrimitive(lib.s("name")))
            if (data == lib.o("data")) return@launch
            val r = System.currentTimeMillis()
            patchItem(id) { it.with("data" to data, "rev" to JsonPrimitive(r), "edited" to JsonPrimitive(true)) }
            ImageGenStore.update(cid) { it.with("templateRevs" to JsonObject(it.o("templateRevs").orEmptyObj() + (id to JsonPrimitive(r)))) }
        }
    }

    /** 새 캐릭터: '처음 쓰는 템플릿', 없으면 첫 기본 템플릿, 없으면 빈 기본 템플릿. */
    fun newProjectState(base: JsonObject): JsonObject {
        (favorite() ?: items.firstOrNull { it.b("base") && it.s("id") != EMPTY_ID })?.let { f -> Templates.importTemplate(base, f.o("data"))?.let { return it.with("templateName" to JsonPrimitive(f.s("name")), "templateId" to JsonPrimitive(f.s("id"))) } }
        return (Templates.importTemplate(base, emptyData) ?: base).with("templateName" to JsonPrimitive(EMPTY_LABEL), "templateId" to JsonPrimitive(EMPTY_ID))
    }

    /** On opening the manager: every template this character has is put in the library (original TemplateManager effect). */
    fun syncFrom(cid: String) {
        load()
        val g = ImageGenStore.load(cid)
        Templates.all(g).forEach { (t, isCurrent) ->
            if (items.any { it.s("id") == t.id }) return@forEach
            val id = if (!isCurrent || (t.id != "current" && g.sOrNull("templateId") != null)) t.id else newLibId("tpl")
            add(t.name, Templates.exportTemplate(Templates.asState(g, t)), id)
            patchItem(id) { it.with("owner" to JsonPrimitive(cid)) }   // 이 캐릭터 것 (다른 캐릭터 목록엔 안 보임)
            if (isCurrent && id != t.id) ImageGenStore.update(cid) { it.with("templateId" to JsonPrimitive(id)) }
        }
    }
}

/** settings/art-styles.json (module 909). data uses the original keys ("model name", Steps, …). */
/** 앱에 보관하는 이미지 캐릭터 (외형 블록 · 의상 폴더 · 크기 · 자유 프롬프트). 어느 봇에서든 '저장된 캐릭터'로 새로 추가. */
object SavedCharacters : JsonLibrary("saved-characters.json", "chr") {
    /** 같은 이름이 있으면 덮어씀. */
    fun save(name: String, c: JsonObject) {
        load()
        val n = name.trim().ifBlank { c.s("name").ifBlank { "캐릭터" } }
        val data = JsonObject(c - "id")
        items.firstOrNull { it.s("name") == n }?.let { setData(it.s("id"), data) } ?: add(n, data)
    }
}

object StyleLibrary : JsonLibrary("art-styles.json", "sty") {
    const val KIND = "art-style"

    fun fromStyle(style: JsonObject?): JsonObject = buildJsonObject {
        put("model name", JsonPrimitive(style.s("model"))); put("Steps", num(style.d("steps") ?: 28.0))
        put("Prompt Guidance", num(style.d("guidance") ?: 5.0)); put("Prompt Guidance Rescale", num(style.d("rescale") ?: 0.0))
        put("Sampler", JsonPrimitive(style.s("sampler"))); put("Art style prompt", JsonPrimitive(style.s("prompt"))); put("Art style negative", JsonPrimitive(style.s("negative")))
        put("Quality tags", JsonPrimitive(style.s("quality")))  // SGU 전용 (0.9.31 퀄리티 태그 칸)
    }

    /** 같은 이름이 있으면 그걸 덮어씀 (같은 이름이 여러 개 생겨 엉뚱한 걸 불러오던 문제). */
    fun saveAs(name: String, data: JsonObject) {
        load()
        val n = name.trim().ifBlank { "그림체" }
        val same = items.firstOrNull { it.s("name") == n }
        if (same != null) setData(same.s("id"), data) else add(n, data)
    }

    /** Fields to put into style (only the ones present and valid), like the original apply / favoriteStylePatch. */
    fun patch(data: JsonObject?): List<Pair<String, JsonElement>>? {
        if (data == null) return null
        fun n(k: String) = (data[k] as? JsonPrimitive)?.content?.toDoubleOrNull()
        return buildList {
            data.s("model name").takeIf { it.isNotBlank() }?.let { add("model" to JsonPrimitive(it)) }
            n("Steps")?.let { add("steps" to num(it)) }
            n("Prompt Guidance")?.let { add("guidance" to num(it)) }
            n("Prompt Guidance Rescale")?.let { add("rescale" to num(it)) }
            data.s("Sampler").takeIf { s -> NaiModels.samplers.any { it.first == s } }?.let { add("sampler" to JsonPrimitive(it)) }
            (data["Art style prompt"] as? JsonPrimitive)?.let { if (it.isString) add("prompt" to it) }
            (data["Art style negative"] as? JsonPrimitive)?.let { if (it.isString) add("negative" to it) }
            // 예전에 저장한 그림체엔 이 칸이 없음 → 그때는 지금 퀄리티 태그를 그대로 둠
            (data["Quality tags"] as? JsonPrimitive)?.let { if (it.isString) add("quality" to it) }
        }
    }
}

/**
 * Batch generation and compression that keep running when you leave the screen (original useRunStore + runPresets).
 * One job per character; NovelAI only takes one image at a time, so presets run one after another.
 */
object GenRun {
    data class Progress(val done: Int, val total: Int, val startedAt: Long, val est: Long?)
    val progress = androidx.compose.runtime.mutableStateMapOf<String, Progress>()
    val current = androidx.compose.runtime.mutableStateMapOf<String, String>()
    val error = androidx.compose.runtime.mutableStateMapOf<String, String>()
    val compressing = androidx.compose.runtime.mutableStateMapOf<String, Pair<Int, Int>>()
    val compressMsg = androidx.compose.runtime.mutableStateMapOf<String, String>()
    private val jobs = mutableMapOf<String, kotlinx.coroutines.Job>()
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)

    fun running(cid: String) = progress.containsKey(cid)

    /** Module 1686 remainingSeconds / formatEta. */
    fun eta(p: Progress?): String {
        val s = p?.est ?: return "계산 중"
        return "%02d분 %02d초".format(s / 60, s % 60)
    }

    fun run(cid: String, presetIds: List<String>, n: Int) {
        if (running(cid) || presetIds.isEmpty()) return
        val total = presetIds.size * n.coerceAtLeast(1)
        val start = System.currentTimeMillis()
        error.remove(cid)
        progress[cid] = Progress(0, total, start, null)
        jobs[cid] = scope.launch {
            var done = 0
            try {
                outer@ for (pid in presetIds) for (k in 0 until n.coerceAtLeast(1)) {
                    if (ImageGenStore.preset(ImageGenStore.load(cid), pid) == null) break@outer
                    current[cid] = pid
                    try { ImageGenStore.generateForPreset(cid, pid) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) {
                        error[cid] = e.message ?: "생성 실패"; break@outer
                    }
                    done++
                    val el = System.currentTimeMillis() - start
                    progress[cid] = Progress(done, total, start, if (done > 0 && el > 0) Math.ceil(el / 1000.0 * (total - done) / done).toLong() else null)
                }
            } finally {
                progress.remove(cid); current.remove(cid); jobs.remove(cid)
            }
        }
    }

    /** 작업실 free-prompt run (module 903 genFreeRun): n images, optionally added as character icons. */
    fun runFree(cid: String, charId: String, n: Int, addAsIcon: Boolean) {
        if (running(cid)) return
        val total = n.coerceIn(1, 2)
        val start = System.currentTimeMillis()
        error.remove(cid)
        progress[cid] = Progress(0, total, start, null)
        jobs[cid] = scope.launch {
            try {
                for (k in 0 until total) {
                    current[cid] = charId
                    val name = try { ImageGenStore.generateForCharacter(cid, charId) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) {
                        error[cid] = e.message ?: "생성 실패"; break
                    }
                    if (addAsIcon) {
                        val cname = ImageGenStore.character(ImageGenStore.load(cid), charId)?.s("name") ?: "image"
                        ImageGenStore.addAsIcon(cid, ImageGenStore.imageFile(cid, name), cname)
                    }
                    val el = System.currentTimeMillis() - start
                    progress[cid] = Progress(k + 1, total, start, if (el > 0) Math.ceil(el / 1000.0 * (total - k - 1) / (k + 1)).toLong() else null)
                }
            } finally { progress.remove(cid); current.remove(cid); jobs.remove(cid) }
        }
    }

    fun stop(cid: String) { jobs[cid]?.cancel() }

    fun compress(cid: String, webp: Boolean, quality: Int, onlyHeavy: Boolean) {
        if (compressing.containsKey(cid)) return
        val n = ImageGenStore.countCompressTargets(cid, onlyHeavy)
        if (n == 0) { compressMsg[cid] = "압축할 이미지가 없습니다."; return }
        compressMsg.remove(cid)
        compressing[cid] = 0 to n
        scope.launch {
            try {
                val r = ImageGenStore.compress(cid, webp, quality, onlyHeavy) { d, t -> compressing[cid] = d to t }
                compressMsg[cid] = "${r.converted}장 변환 · ${(maxOf(0L, r.saved) / 1024)}KB 절약"
            } catch (e: Throwable) {
                compressMsg[cid] = e.message ?: "압축 실패"
            } finally { compressing.remove(cid) }
        }
    }
}
