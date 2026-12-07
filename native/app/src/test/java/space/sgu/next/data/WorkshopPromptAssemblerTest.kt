package space.sgu.next.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.objList
import space.sgu.next.data.character.CardCodec
import space.sgu.next.data.image.ImageGenDocument
import space.sgu.next.data.image.ImageGenRepository
import space.sgu.next.data.image.ImageGender
import space.sgu.next.data.preset.BuiltinPromptsRepository
import space.sgu.next.data.preset.PromptBlockRole
import space.sgu.next.data.preset.PromptBlockType
import space.sgu.next.data.preset.PromptPresetRepository
import space.sgu.next.data.settings.SettingsRepository
import space.sgu.next.data.workshop.CardWorkshopBridge
import space.sgu.next.data.workshop.LoadedReferenceContent
import space.sgu.next.data.workshop.PromptAssembler
import space.sgu.next.data.workshop.WorkshopTurn
import java.io.File

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class WorkshopPromptAssemblerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun chatRangesCachePointsPrefillAndProviderFlagsWork() = runTest {
        val dir = tempFolder.newFolder("ws_test")
        val settingsRepo = SettingsRepository(File(dir, "settings.json"))
        val scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
        val builtin = BuiltinPromptsRepository(settingsRepo, scope)

        // 7 prior done turns (14 msgs) + 1 current user command = 15 total chat messages
        val turns = (1..7).map { i ->
            WorkshopTurn(id = "t$i", command = "명령 $i", response = "답변 $i", status = "done")
        }
        val blocks = PromptPresetRepository.defaultBlocks() +
            PromptPresetRepository.newBlockOf(PromptBlockType.Text, PromptBlockRole.Bot, "프리필")
                .copy(text = "{\"message\": \"")

        val card = CardCodec.blankCard("나미", "")
        val assembled = PromptAssembler.assemble(
            PromptAssembler.Input(
                blocks = blocks,
                card = card,
                imageDoc = ImageGenDocument(),
                hideImageNegative = true,
                viewFields = setOf("name", "description"),
                editFields = setOf("description"),
                references = listOf(LoadedReferenceContent("r1", "세계관", "text", "메모", "마법 학원 배경")),
                turns = turns,
                currentCommand = "지금 입력",
                userName = "테스터",
                builtin = builtin,
            ),
        )

        // Check chat range slicing
        assertEquals(0 until 5, PromptAssembler.sliceChatRange(15, 0, "-10"))
        assertEquals(5 until 14, PromptAssembler.sliceChatRange(15, -10, "-1"))
        assertEquals(14 until 15, PromptAssembler.sliceChatRange(15, -1, "end"))

        // Reference slot, field data, editable schema, current command, and bot prefill must all appear
        val preview = assembled.previewText()
        assertTrue(preview.contains("마법 학원 배경"))
        assertTrue(preview.contains("나미"))
        assertTrue(preview.contains("지금 입력"))
        assertEquals("{\"message\": \"", assembled.prefill)
        assertTrue(assembled.messages.any { it.cacheAfter })

        // First System Prompt + Alternate Role flags
        val flagged = PromptAssembler.applyProviderFlags(assembled.messages, firstSystem = true, alternateRole = true)
        assertEquals("system", flagged.first().role)
        assertTrue(flagged.drop(1).none { it.role == "system" })
        for (i in 1 until flagged.size) {
            assertFalse(flagged[i].role == flagged[i - 1].role)
        }
    }

    @Test
    fun cardFullOverwriteAndUndoRestoreExactSnapshot() {
        val originalData = CardWorkshopBridge.dataOf(CardCodec.blankCard("초기이름", ""))
        val snap = CardWorkshopBridge.snapshotDataField(originalData, "description")
        val edited = CardWorkshopBridge.applyDataEdit(originalData, "description", JsonPrimitive("새 디스크립션 전체"))
        assertEquals("새 디스크립션 전체", CardWorkshopBridge.serializeDataField(edited, "description"))

        val restored = CardWorkshopBridge.restoreDataSnapshot(edited, "description", snap)
        assertEquals("", CardWorkshopBridge.serializeDataField(restored, "description"))
    }

    @Test
    fun imageFlatPatchAutoCreatesFoldersAndExpandsFolderInPreset() = runTest {
        val root = tempFolder.newFolder("img_flat")
        File(root, "c777").mkdirs()
        val repo = ImageGenRepository(root)
        val cid = repo.addCharacter("c777", "나미", ImageGender.Girl)

        // Flat patch auto-creates "교복" folder and child blocks in one edit
        val patchRes = repo.applyAiEdit(
            characterId = "c777",
            field = "genCharacters",
            op = "patch",
            targetId = cid,
            value = buildJsonObject {
                put("outfit", "교복")
                put(
                    "blocks",
                    buildJsonObject {
                        put("헤어스타일", "long silver hair")
                        put("교복/블레이저", "navy blazer")
                        put("교복/치마", "pleated skirt")
                    },
                )
            },
        )
        assertTrue(patchRes.isSuccess)

        val doc = repo.load("c777")
        val flatJson = ImageGenRepository.serializeForAi(doc, "genCharacters", hideNegative = true)
        val parsed = JsonCodec.parseObjectOrNull(flatJson)!!
        val cObj = parsed.objList("characters").first()
        val blocksMap = cObj["blocks"] as JsonObject
        assertEquals("long silver hair", (blocksMap["헤어스타일"] as JsonPrimitive).content)
        assertEquals("navy blazer", (blocksMap["교복/블레이저"] as JsonPrimitive).content)
        assertTrue("empty" in cObj)

        // Preset add with folder shorthand "교복" and compact pos "3,2"
        val presetRes = repo.applyAiEdit(
            characterId = "c777",
            field = "genTemplate",
            op = "add",
            targetId = null,
            value = JsonCodec.parseObjectOrNull(
                """{"name":"미소","assetPrompt":"1girl, solo","chars":[{"gender":"girl","characterId":"$cid","blocks":["헤어스타일","교복"],"prompt":"smile","pos":"3,2"}]}""",
            ),
        )
        assertTrue(presetRes.isSuccess)
        val slot = repo.load("c777").presets.first().chars.first()
        assertEquals(listOf("헤어스타일", "교복/블레이저", "교복/치마"), slot.blocks)
        assertEquals("custom", slot.pos.mode)
        assertEquals(3, slot.pos.col)
        assertEquals(2, slot.pos.row)
    }
}
