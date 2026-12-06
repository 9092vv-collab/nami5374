package space.sgu.next.data

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.string
import space.sgu.next.data.character.CharacterRepository
import space.sgu.next.data.reference.ReferenceActivation
import space.sgu.next.data.reference.ReferenceKind
import space.sgu.next.data.reference.ReferenceRepository
import space.sgu.next.data.settings.SettingsRepository
import java.io.File

class LegacyCompatibilityTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun characterRepositoryReadsLegacyMetaAndCardWithoutMutatingDisk() = runTest {
        val root = tempFolder.newFolder("characters")
        File(root, "folders.json").writeText("""["판타지","현대"]""")

        val charWithSum = File(root, "c1").apply { mkdirs() }
        val card1 = File(charWithSum, "card.json").apply { writeText("""{"data":{"name":"OldName"}}""") }
        val meta1 = File(charWithSum, "meta.json").apply {
            writeText("""{"folder":"판타지","updated":2000,"sum":1,"name":"엘프 궁수","creator":"나미","tagline":"숲의 경계"}""")
        }
        File(charWithSum, "icon.png").writeBytes(byteArrayOf(1, 2, 3))

        val charNoSum = File(root, "c2").apply { mkdirs() }
        File(charNoSum, "card.json").writeText("""{"data":{"name":"마법사","creator":"작가","description":"첫 줄\n두번째 줄"}}""")
        File(charNoSum, "meta.json").writeText("""{"updated":1000}""")

        val beforeMeta1 = meta1.readText()
        val beforeCard1 = card1.readText()

        val repo = CharacterRepository(root)
        repo.refresh()
        val state = repo.state.value

        assertEquals(false, state.loading)
        assertEquals(listOf("판타지", "현대"), state.folders)
        assertEquals(2, state.items.size)
        assertEquals("엘프 궁수", state.items[0].name)
        assertEquals("판타지", state.items[0].folder)
        assertNotNull(state.items[0].iconFile)
        assertEquals("마법사", state.items[1].name)
        assertEquals("첫 줄 두번째 줄", state.items[1].tagline)

        // Read-only guarantee
        assertEquals(beforeMeta1, meta1.readText())
        assertEquals(beforeCard1, card1.readText())
    }

    @Test
    fun referenceRepositoryReadsLegacyIndexAndFoldersWithoutSeeding() = runTest {
        val root = tempFolder.newFolder("references")
        File(root, "folders.json").writeText("""[{"id":"f1","name":"세계관"}]""")
        File(root, "index.json").writeText(
            """[{"id":"r1","name":"대륙 지도","kind":"text","mode":"always","folderId":"f1","note":"기본 설정","ext":"txt","createdAt":500}]"""
        )

        val repo = ReferenceRepository(root)
        repo.refresh()
        val state = repo.state.value

        assertEquals(false, state.loading)
        assertEquals(1, state.folders.size)
        assertEquals("세계관", state.folders[0].name)
        assertEquals(1, state.items.size)
        assertEquals("대륙 지도", state.items[0].name)
        assertEquals(ReferenceKind.Text, state.items[0].kind)
        assertEquals(ReferenceActivation.Always, state.items[0].activation)
        assertTrue("Must not auto-create seeded.json", !File(root, "seeded.json").exists())
    }

    @Test
    fun settingsRepositoryPreservesUnknownLegacyKeys() = runTest {
        val file = File(tempFolder.root, "settings.json")
        file.writeText(
            """{"version":1,"userName":"자기","creatorName":"나미","providers":[{"id":"p1"}],"models":[{"id":"m1"},{"id":"m2"}],"imageStyle":{"model":"nai-diffusion-5-full"},"legacyCustomField":"keep-me"}"""
        )

        val repo = SettingsRepository(file)
        repo.load()
        assertEquals(1, repo.summary.value.providerCount)
        assertEquals(2, repo.summary.value.modelCount)
        assertEquals("자기", repo.summary.value.userName)

        repo.update { it["userName"] = JsonPrimitive("유저") }

        val reread = JsonCodec.parseObjectOrNull(file.readText())
        assertNotNull(reread)
        assertEquals("유저", reread.string("userName"))
        assertEquals("keep-me", reread.string("legacyCustomField"))
        assertTrue(reread?.get("imageStyle") != null)
    }
}
