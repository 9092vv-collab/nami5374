package space.sgu.next.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.objList
import space.sgu.next.core.storage.string
import space.sgu.next.data.image.ImageBlockType
import space.sgu.next.data.image.ImageGenRepository
import space.sgu.next.data.image.ImageGender
import space.sgu.next.data.image.ImagePresetSlot
import space.sgu.next.data.image.ImageSlotPos
import java.io.File

class ImageGenRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun characterIdsBlockNamingEmptySlotAndSameGenderReplaceWork() = runTest {
        val root = tempFolder.newFolder("chars")
        File(root, "c123").mkdirs()
        val repo = ImageGenRepository(root)

        val girl1 = repo.addCharacter("c123", "나미", ImageGender.Girl)
        val girl2 = repo.addCharacter("c123", "루나", ImageGender.Girl)
        val boy1 = repo.addCharacter("c123", "철수", ImageGender.Boy)

        // c + 3 chars
        assertTrue(girl1.matches(Regex("^c[0-9a-z]{3}$")))
        assertTrue(girl2.matches(Regex("^c[0-9a-z]{3}$")))
        assertTrue(boy1.matches(Regex("^c[0-9a-z]{3}$")))

        // Whitespace-insensitive duplicate naming -> (1)
        val f1 = repo.addBlock("c123", girl1, "교복", ImageBlockType.Folder)
        val f2 = repo.addBlock("c123", girl1, "교 복", ImageBlockType.Folder)
        assertEquals("교복", f1)
        assertEquals("교 복 (1)", f2)

        val b1 = repo.addBlock("c123", girl1, "블레이저", ImageBlockType.Prompt, "navy blazer", folderName = "교 복")
        assertEquals("교복/블레이저", b1)

        // Create preset with a girl slot
        val slot = ImagePresetSlot(
            slotId = "s001",
            gender = ImageGender.Girl,
            characterId = girl1,
            blocks = listOf("헤어스타일", "교복/블레이저"),
            prompt = "smiling",
            pos = ImageSlotPos("custom", 2, 1),
        )
        val pid = repo.addPreset("c123", "미소", "1girl, classroom", listOf(slot))

        // Renaming folder updates preset reference automatically
        repo.updateBlock("c123", girl1, "교복", newName = "동복")
        val afterRename = repo.load("c123")
        val updatedBlocks = afterRename.presets.first { it.id == pid }.chars.first().blocks
        assertEquals(listOf("헤어스타일", "동복/블레이저"), updatedBlocks)

        // Deleting girl1 leaves the preset slot as an empty slot with blocks/prompt/pos intact
        repo.deleteCharacter("c123", girl1)
        val afterDelete = repo.load("c123")
        val emptySlot = afterDelete.presets.first { it.id == pid }.chars.first()
        assertNull(emptySlot.characterId)
        assertEquals(listOf("헤어스타일", "동복/블레이저"), emptySlot.blocks)
        assertEquals("smiling", emptySlot.prompt)
        assertEquals(2, emptySlot.pos.col)

        // Replacing with boy1 fails (gender mismatch); replacing with girl2 succeeds and keeps slot config
        assertFalse(repo.replacePresetSlotCharacter("c123", pid, "s001", boy1))
        assertTrue(repo.replacePresetSlotCharacter("c123", pid, "s001", girl2))
        val afterReplace = repo.load("c123").presets.first { it.id == pid }.chars.first()
        assertEquals(girl2, afterReplace.characterId)
        assertEquals(listOf("헤어스타일", "동복/블레이저"), afterReplace.blocks)
        assertEquals("smiling", afterReplace.prompt)
    }

    @Test
    fun aiSerializationAndNoDeletionRuleWork() = runTest {
        val root = tempFolder.newFolder("chars_ai")
        File(root, "c999").mkdirs()
        val repo = ImageGenRepository(root)

        val cid = repo.addCharacter("c999", "나미", ImageGender.Girl)
        repo.addBlock("c999", cid, "교복", ImageBlockType.Folder)
        repo.addBlock("c999", cid, "상의", ImageBlockType.Prompt, "white shirt", folderName = "교복")

        val doc = repo.load("c999")
        val serializedChars = ImageGenRepository.serializeForAi(doc, "genCharacters", hideNegative = true)
        val parsed = JsonCodec.parseObjectOrNull(serializedChars)!!
        val charsArr = parsed.objList("characters")
        assertEquals(1, charsArr.size)
        assertEquals(cid, charsArr[0].string("id"))
        assertEquals("girl", charsArr[0].string("gender"))
        // Negative block must be hidden when hideNegative=true (V5M)
        assertFalse(serializedChars.contains("배제 태그"))

        // AI deletions must be rejected
        assertTrue(repo.applyAiEdit("c999", "genCharacters", "remove_character", cid, null).isFailure)
        assertTrue(repo.applyAiEdit("c999", "genCharacters", "remove_block", cid, buildJsonObject { put("block", "교복/상의") }).isFailure)
        assertTrue(repo.applyAiEdit("c999", "genTemplate", "remove", "p111", null).isFailure)

        // AI add_block & update_block succeed
        assertTrue(
            repo.applyAiEdit(
                "c999",
                "genCharacters",
                "update_block",
                cid,
                buildJsonObject {
                    put("block", "교복/상의")
                    put("text", "white shirt, ribbon")
                },
            ).isSuccess,
        )
        val updated = repo.load("c999").characters.first().findBlockByPath("교복/상의")
        assertEquals("white shirt, ribbon", updated?.text)

        // AI genTemplate update preserves existing slots even if omitted
        val pid = repo.addPreset(
            "c999",
            "테스트",
            "1girl",
            listOf(
                ImagePresetSlot("s101", ImageGender.Girl, cid, listOf("헤어스타일"), "smile"),
                ImagePresetSlot("s102", ImageGender.Boy, null, emptyList(), "standing"),
            ),
        )
        val updateRes = repo.applyAiEdit(
            "c999",
            "genTemplate",
            "update",
            pid,
            JsonObject(
                mapOf(
                    "chars" to JsonArray(
                        listOf(
                            buildJsonObject {
                                put("slotId", "s101")
                                put("prompt", "happy smile")
                            },
                        ),
                    ),
                ),
            ),
        )
        assertTrue(updateRes.isSuccess)
        val slots = repo.load("c999").presets.first { it.id == pid }.chars
        assertEquals(2, slots.size)
        assertEquals("happy smile", slots.first { it.slotId == "s101" }.prompt)
        assertEquals("standing", slots.first { it.slotId == "s102" }.prompt)
    }

    @Test
    fun presetMutualExclusionPositionSyncDeleteModesAndIconGalleryWork() = runTest {
        val root = tempFolder.newFolder("chars_preset_ops")
        File(root, "c777").mkdirs()
        val repo = ImageGenRepository(root)

        val girl = repo.addCharacter("c777", "밀리", ImageGender.Girl)
        val boy = repo.addCharacter("c777", "유저", ImageGender.Boy)

        val pid = repo.addPreset(
            "c777",
            "기본",
            "simple background",
            listOf(
                ImagePresetSlot("s01", ImageGender.Girl, girl, listOf("기본의상/상의", "기본의상/하의"), "neutral"),
                ImagePresetSlot("s02", ImageGender.Boy, boy, listOf("기본의상/상의"), "standing"),
            ),
        )

        // Mutual exclusion: enabling 상반신(탈의) turns off 상반신; enabling 상반신 turns off 상반신(탈의)
        repo.togglePresetSlotBlock("c777", pid, "s01", "상반신(탈의)")
        var blocks = repo.load("c777").presets.first { it.id == pid }.chars.first { it.slotId == "s01" }.blocks
        assertTrue("상반신(탈의)" in blocks)
        assertFalse(blocks.any(ImageGenRepository::isClothedTop))
        assertTrue(blocks.any(ImageGenRepository::isClothedBottom))

        repo.togglePresetSlotBlock("c777", pid, "s01", "기본의상/상의")
        blocks = repo.load("c777").presets.first { it.id == pid }.chars.first { it.slotId == "s01" }.blocks
        assertTrue("상반신" in blocks)
        assertFalse("상반신(탈의)" in blocks)

        // Bottom mutual exclusion
        repo.togglePresetSlotBlock("c777", pid, "s01", "하반신(탈의)")
        blocks = repo.load("c777").presets.first { it.id == pid }.chars.first { it.slotId == "s01" }.blocks
        assertTrue("하반신(탈의)" in blocks)
        assertFalse(blocks.any(ImageGenRepository::isClothedBottom))

        // Dynamic active outfit folder resolution + (탈의) priority in buildPresetJob
        repo.updateBlock("c777", girl, "기본의상/상의", newText = "white blouse")
        repo.updateBlock("c777", girl, "기본의상/하의", newText = "blue skirt")
        repo.addBlock("c777", girl, "교복", ImageBlockType.Folder)
        repo.addBlock("c777", girl, "상의", ImageBlockType.Prompt, "school blazer", folderName = "교복")
        repo.addBlock("c777", girl, "하의", ImageBlockType.Prompt, "plaid skirt", folderName = "교복")
        // Enable 교복 folder (turns off 기본의상)
        repo.toggleBlock("c777", girl, "교복")
        repo.toggleBlock("c777", girl, "교복")
        // Turn 하반신 back on so both 상반신/하반신 are active on the preset
        repo.togglePresetSlotBlock("c777", pid, "s01", "하반신")
        val docWithSchool = repo.load("c777")
        val style = space.sgu.next.data.style.ArtStyleConfig()
        val jobSchool = repo.buildPresetJob(docWithSchool, docWithSchool.presets.first { it.id == pid }, style)
        assertTrue(jobSchool.chars[0].prompt.contains("school blazer"))
        assertTrue(jobSchool.chars[0].prompt.contains("plaid skirt"))
        assertFalse(jobSchool.chars[0].prompt.contains("white blouse"))

        // Enable 상반신(탈의) -> (탈의) has priority, school blazer must NOT appear!
        repo.updateBlock("c777", girl, "상반신(탈의)", newText = "topless")
        repo.togglePresetSlotBlock("c777", pid, "s01", "상반신(탈의)")
        val docTopless = repo.load("c777")
        val jobTopless = repo.buildPresetJob(docTopless, docTopless.presets.first { it.id == pid }, style)
        assertTrue(jobTopless.chars[0].prompt.contains("topless"))
        assertFalse(jobTopless.chars[0].prompt.contains("school blazer"))
        assertTrue(jobTopless.chars[0].prompt.contains("plaid skirt"))

        // 5x5 position sync: setting one slot to custom makes all slots custom with distinct cells
        repo.setPresetSlotPos("c777", pid, "s01", "custom", 1, 2)
        var slots = repo.load("c777").presets.first { it.id == pid }.chars
        assertEquals("custom", slots[0].pos.mode)
        assertEquals(1, slots[0].pos.col)
        assertEquals(2, slots[0].pos.row)
        assertEquals("custom", slots[1].pos.mode)
        assertFalse(slots[0].pos.col == slots[1].pos.col && slots[0].pos.row == slots[1].pos.row)

        // Setting auto resets all slots to auto
        repo.setPresetSlotPos("c777", pid, "s01", "auto")
        slots = repo.load("c777").presets.first { it.id == pid }.chars
        assertTrue(slots.all { it.pos.mode == "auto" })

        // Delete images only vs delete preset
        val imgFile = repo.imageFile("c777", "p_img_1.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val pid2 = repo.addPreset("c777", "삭제대상", "", emptyList())
        // Seed preview image & register as icon
        val preview = repo.imageFile("c777", "free_preview.png").apply { writeBytes(byteArrayOf(9, 8, 7)) }
        val docFile = repo.imageGenFile("c777")
        val rawObj = JsonCodec.parseObjectOrNull(docFile.readText())!!
        docFile.writeText(JsonCodec.encode(JsonObject(rawObj + ("preview" to JsonPrimitive(preview.name)))))
        assertTrue(repo.registerPreviewAsIcon("c777"))
        assertTrue(preview.name in repo.load("c777").iconGallery)
        repo.removeIconFromGallery("c777", preview.name)
        assertFalse(preview.name in repo.load("c777").iconGallery)

        // deletePresetImagesOnly keeps preset; deletePresets removes it
        repo.deletePresetImagesOnly("c777", setOf(pid))
        assertTrue(repo.load("c777").presets.any { it.id == pid })
        repo.deletePresets("c777", setOf(pid2))
        assertFalse(repo.load("c777").presets.any { it.id == pid2 })
        assertTrue(imgFile.exists()) // unrelated file untouched
    }

    @Test
    fun defaultBlocksFolderExclusivityPinnedTemplateAndNamiEditPatchWork() = runTest {
        val root = tempFolder.newFolder("chars_v3")
        File(root, "c888").mkdirs()
        val repo = ImageGenRepository(root)

        val g1 = repo.addCharacter("c888", "하나", ImageGender.Girl)
        val g2 = repo.addCharacter("c888", "둘", ImageGender.Girl)
        val char1 = repo.load("c888").characters.first { it.id == g1 }
        val paths = char1.blocks.map { it.path }
        assertTrue("기본의상/상의" in paths)
        assertTrue("기본의상/하의" in paths)
        assertFalse("상반신" in paths)
        assertFalse("하반신" in paths)

        // Single-active-folder rule: adding & enabling a second folder disables 기본의상
        repo.addBlock("c888", g1, "교복", ImageBlockType.Folder)
        // Toggle 교복 off then on -> 기본의상 must be turned off
        repo.toggleBlock("c888", g1, "교복")
        repo.toggleBlock("c888", g1, "교복")
        val afterFolder = repo.load("c888").characters.first { it.id == g1 }
        assertTrue(afterFolder.findBlockByPath("교복")!!.enabled)
        assertFalse(afterFolder.findBlockByPath("기본의상")!!.enabled)

        // Clothed <-> Undressed mutual exclusion in toggleBlock:
        // 상반신(탈의) turns off ONLY 기본의상/상의 (keeps 기본의상/하의 ON!)
        repo.toggleBlock("c888", g1, "상반신(탈의)")
        val afterUndress = repo.load("c888").characters.first { it.id == g1 }
        assertTrue(afterUndress.findBlockByPath("상반신(탈의)")!!.enabled)
        assertFalse(afterUndress.findBlockByPath("기본의상/상의")!!.enabled)
        assertTrue(afterUndress.findBlockByPath("기본의상/하의")!!.enabled)

        // Template isolation: applyTemplate loads that template's own characters cleanly (does NOT leak edits from another template)
        val tplA = space.sgu.next.data.image.SavedImageTemplate(
            id = "tA",
            name = "템플릿A",
            presetCount = 1,
            favorite = false,
            isBuiltIn = false,
            data = buildJsonObject {
                put("characters", JsonArray(listOf(buildJsonObject {
                    put("id", "tcA")
                    put("name", "에이")
                    put("gender", "girl")
                    put("blocks", JsonArray(listOf(buildJsonObject {
                        put("name", "얼굴")
                        put("type", "prompt")
                        put("text", "blue eyes")
                    })))
                })))
                put("presets", JsonArray(listOf(buildJsonObject {
                    put("name", "미소")
                    put("chars", JsonArray(listOf(buildJsonObject {
                        put("characterId", "tcA")
                        put("gender", "girl")
                        put("blocks", JsonArray(listOf(JsonPrimitive("얼굴"))))
                    })))
                })))
            },
        )
        val tplB = space.sgu.next.data.image.SavedImageTemplate(
            id = "tB",
            name = "템플릿B",
            presetCount = 1,
            favorite = false,
            isBuiltIn = false,
            data = buildJsonObject {
                put("characters", JsonArray(listOf(buildJsonObject {
                    put("id", "tcB")
                    put("name", "비")
                    put("gender", "girl")
                    put("blocks", JsonArray(listOf(buildJsonObject {
                        put("name", "얼굴")
                        put("type", "prompt")
                        put("text", "green eyes")
                    })))
                })))
                put("presets", JsonArray(emptyList()))
            },
        )
        repo.applyTemplate("c888", tplA)
        val charA = repo.load("c888").characters.first()
        assertEquals("blue eyes", charA.findBlockByPath("얼굴")?.text)
        assertEquals(charA.id, repo.load("c888").presets.first().chars.first().characterId)
        // Edit charA's block, then switch to tplB -> tplB must NOT have charA's edit
        repo.updateBlock("c888", charA.id, "얼굴", newText = "red eyes")
        repo.applyTemplate("c888", tplB)
        val charB = repo.load("c888").characters.first()
        assertEquals("green eyes", charB.findBlockByPath("얼굴")?.text)

        // Saved character add + overwrite
        val saved = space.sgu.next.data.image.SavedImageCharacter(
            id = "sc1",
            name = "저장캐",
            gender = ImageGender.Girl,
            blocks = listOf(space.sgu.next.data.image.ImageTagBlock("커스텀블록", text = "red eyes")),
        )
        val addedId = repo.addCharacterFromSaved("c888", saved)
        assertEquals("red eyes", repo.load("c888").characters.first { it.id == addedId }.findBlockByPath("커스텀블록")?.text)
        repo.overwriteCharacterFromSaved("c888", charB.id, saved)
        assertEquals(1, repo.load("c888").characters.first { it.id == charB.id }.blocks.size)

        // <nami_edit> unescaped multiline partial patch parsing & CardWorkshopBridge application
        val rawAiReply = """
            외형 부분만 깔끔하게 수정했어요!
            <nami_edit field="description" op="patch">
            <old>
            eyes: blue
            </old>
            <new>
            eyes: "emerald green"
            hair: silver
            </new>
            </nami_edit>
        """.trimIndent()
        val parsed = space.sgu.next.data.preset.PromptPresetRepository.parseMainOutput(rawAiReply)
        assertTrue(parsed.structured)
        assertEquals("외형 부분만 깔끔하게 수정했어요!", parsed.message)
        assertEquals(1, parsed.editsJson.size)
        val editObj = parsed.editsJson[0] as JsonObject
        val initialData = buildJsonObject { put("description", "name: Nami\neyes: blue\nage: 20") }
        val patchedData = space.sgu.next.data.workshop.CardWorkshopBridge.applyDataEdit(
            data = initialData,
            fieldId = "description",
            value = editObj["value"],
            op = editObj.string("op"),
            editObj = editObj,
        )
        assertEquals("name: Nami\neyes: \"emerald green\"\nhair: silver\nage: 20", patchedData.string("description"))
    }
}
