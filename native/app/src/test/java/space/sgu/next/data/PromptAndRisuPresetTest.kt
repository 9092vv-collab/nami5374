package space.sgu.next.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.sgu.next.core.storage.string
import space.sgu.next.data.preset.PromptPresetRepository
import space.sgu.next.data.preset.RisuPresetCodec
import space.sgu.next.data.settings.SettingsRepository
import java.io.File

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PromptAndRisuPresetTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun promptPresetCrudExportImportAndResponseParserWork() = runTest {
        val dir = tempFolder.newFolder("presets_test")
        val settingsRepo = SettingsRepository(File(dir, "settings.json"))
        val scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
        val repo = PromptPresetRepository(settingsRepo, scope)

        assertEquals(1, repo.state.value.presets.size)
        assertEquals(10, repo.state.value.presets[0].blocks.size)

        val addedId = repo.addPreset("커스텀 프리셋")
        repo.setActivePreset(addedId)
        assertEquals(addedId, repo.state.value.activePresetId)

        val exported = repo.exportPresetsJson(listOf(repo.state.value.activePreset!!))
        val importedIds = repo.importPresetsJson(exported)
        assertEquals(1, importedIds.size)
        assertEquals(3, repo.state.value.presets.size)

        // 1) Pure SGU JSON output
        val p1 = PromptPresetRepository.parseMainOutput(
            """{"message":"디스크립션을 작성했어요.","edits":[{"field":"description","op":"set","value":"새 본문"}]}""",
        )
        assertTrue(p1.structured)
        assertEquals("디스크립션을 작성했어요.", p1.message)
        assertEquals(1, p1.editsJson.size)

        // 2) Prose + trailing JSON block
        val p2 = PromptPresetRepository.parseMainOutput(
            "첫 메시지를 다듬었어요!\n\n```json\n{\"edits\":[{\"field\":\"firstMessage\",\"op\":\"set\",\"value\":\"안녕?\"}]}\n```",
        )
        assertTrue(p2.structured)
        assertEquals("첫 메시지를 다듬었어요!", p2.message)
        assertEquals(1, p2.editsJson.size)

        // 3) Streaming partial message extraction
        val partial = """{"message": "줄바꿈\n테스트 중"""
        assertEquals("줄바꿈\n테스트 중", PromptPresetRepository.extractStreamingMessage(partial))
    }

    @Test
    fun risuPresetCodecRoundTripsRisupBinaryLosslessly() {
        val sample = JsonObject(
            mapOf(
                "name" to JsonPrimitive("테스트 리스 프리셋"),
                "openAIKey" to JsonPrimitive("secret-should-be-scrubbed"),
                "customPromptTemplateToggle" to JsonPrimitive("nsfw=NSFW 켜기"),
                "promptTemplate" to JsonArray(
                    listOf(
                        RisuPresetCodec.newPlainBlock(),
                    ),
                ),
            ),
        )

        val encoded = RisuPresetCodec.encodeRisup(sample)
        val decoded = RisuPresetCodec.decode(encoded, "sample.risup")

        assertEquals("테스트 리스 프리셋", decoded.string("name"))
        assertEquals("", decoded.string("openAIKey"))
        assertEquals("nsfw=NSFW 켜기", decoded.string("customPromptTemplateToggle"))
        assertEquals(1, RisuPresetCodec.items(decoded).size)
    }
}
