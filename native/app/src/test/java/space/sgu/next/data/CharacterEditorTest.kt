package space.sgu.next.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.sgu.next.data.character.CardCodec
import space.sgu.next.data.character.CardFields
import space.sgu.next.data.character.CharacterRepository
import java.io.File

class CharacterEditorTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun characterCrudFolderAndUnknownFieldPreservationWork() = runTest {
        val root = tempFolder.newFolder("chars")
        val repo = CharacterRepository(root)

        repo.addFolder("판타지")
        val id = repo.createCharacter(defaultCreator = "나미", folder = "판타지")
        assertEquals(1, repo.state.value.items.size)
        assertEquals("판타지", repo.state.value.items[0].folder)

        // Inject an unknown custom field directly into card.data, then update name via updateCardData
        repo.updateCardData(id) { d ->
            JsonObject(d + ("unknownExtensionField" to JsonPrimitive("keep-me")))
        }
        repo.updateCardData(id) { d ->
            CardCodec.setAt(d, CardFields.NAME, JsonPrimitive("엘프 궁수"))
        }

        val reloadedData = repo.readCard(id)["data"] as JsonObject
        assertEquals("엘프 궁수", CardCodec.getString(reloadedData, CardFields.NAME))
        assertEquals("keep-me", CardFields.str(reloadedData, "unknownExtensionField"))

        // Duplicate preserves name + " 사본"
        val copyId = repo.duplicateCharacter(id)
        assertEquals(2, repo.state.value.items.size)
        assertEquals("엘프 궁수 사본", repo.state.value.items.first { it.id == copyId }.name)

        // Deleting folder keeps characters and moves them out
        repo.deleteFolder("판타지")
        assertEquals(2, repo.state.value.items.size)
        assertTrue(repo.state.value.items.all { it.folder == null })

        repo.deleteCharacter(copyId)
        assertEquals(1, repo.state.value.items.size)
    }

    @Test
    fun lorebookFolderSyncAndScriptFieldsRoundTrip() {
        var data = JsonObject(emptyMap())
        val (d1, folderIdx) = CardFields.addLore(data, CardFields.newLoreFolder("세계관"))
        data = d1
        val folderKey = CardFields.loreFolderKey(CardFields.loreEntries(data)[folderIdx])
        val (d2, entryIdx) = CardFields.addLore(data, CardFields.newLoreEntry(folderKey))
        data = d2

        // Toggle folder always-active -> propagates to child
        data = CardFields.setLoreFolderAlways(data, folderIdx, true)
        assertTrue(CardFields.bool(CardFields.loreEntries(data)[entryIdx], "constant"))

        // Removing folder moves child to top level
        data = CardFields.removeLore(data, folderIdx)
        val remaining = CardFields.loreEntries(data)
        assertEquals(1, remaining.size)
        assertEquals("", CardFields.str(remaining[0], "folder"))

        // Regex + Lua Trigger + Bias round trip
        val (d3, rxIdx) = CardFields.appendList(data, CardFields.REGEX_SCRIPTS, CardFields.newRegex())
        data = CardFields.setListAt(
            d3,
            CardFields.REGEX_SCRIPTS,
            rxIdx,
            CardFields.buildRegex(CardFields.newRegex(), "상태창", "<stat>", "<div>stat</div>", "editdisplay", "g", true, false),
        )
        assertEquals("상태창", CardFields.str(CardFields.regexList(data)[0], "comment"))

        val lua = CardFields.TriggerData(CardFields.TriggerMode.Lua, "function onOutput() end")
        data = CardCodec.setAt(data, CardFields.TRIGGER_SCRIPT, CardFields.buildTriggerJson(lua, lowLevel = true))
        val readBackTrigger = CardFields.readTrigger(data)
        assertEquals(CardFields.TriggerMode.Lua, readBackTrigger.mode)
        assertEquals("function onOutput() end", readBackTrigger.code)

        data = CardFields.setBias(data, listOf(CardFields.BiasRow("금지어", -5.0)))
        val bias = CardFields.readBias(data)
        assertEquals(1, bias.size)
        assertEquals("금지어", bias[0].text)
        assertEquals(-5.0, bias[0].value, 0.001)
    }

    @Test
    fun importJsonCardFileWorksAndRejectsInvalid() = runTest {
        val root = tempFolder.newFolder("import_chars")
        val repo = CharacterRepository(root)
        val sampleJson = File(tempFolder.root, "sample.json").apply {
            writeText("""{"spec":"chara_card_v3","spec_version":"3.0","data":{"name":"가져온 봇","creator":"테스터","description":"설명"}}""")
        }
        val importedId = repo.importCardFile(sampleJson)
        val item = repo.state.value.items.firstOrNull { it.id == importedId }
        assertNotNull(item)
        assertEquals("가져온 봇", item?.name)
        assertEquals("테스터", item?.creator)
        assertFalse(repo.state.value.items.isEmpty())

        val badJson = File(tempFolder.root, "bad.json").apply { writeText("not json") }
        val failed = runCatching { repo.importCardFile(badJson) }.isFailure
        assertTrue(failed)
        assertNull(repo.state.value.items.firstOrNull { it.name == "bad" })
    }
}
