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
}
