package space.sgu.next.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.sgu.next.core.platform.PlatformBridge
import space.sgu.next.core.storage.SecretVault
import space.sgu.next.core.storage.string
import space.sgu.next.data.background.BackgroundWorkRepository
import space.sgu.next.data.preset.BuiltinPromptsCatalog
import space.sgu.next.data.preset.BuiltinPromptsRepository
import space.sgu.next.data.preset.PromptBlockRole
import space.sgu.next.data.preset.PromptBlockType
import space.sgu.next.data.preset.PromptPresetRepository
import space.sgu.next.data.preset.RisuPresetCodec
import space.sgu.next.data.settings.SettingsRepository
import java.io.File

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PromptAndRisuPresetTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun promptPresetCrudRolesPrefillAndResponseParserWork() = runTest {
        val dir = tempFolder.newFolder("presets_test")
        val settingsRepo = SettingsRepository(File(dir, "settings.json"))
        val scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
        val repo = PromptPresetRepository(settingsRepo, scope)

        assertEquals(1, repo.state.value.presets.size)
        val defaults = repo.state.value.presets[0].blocks
        assertEquals(10, defaults.size)
        // Default roles: 메인 지시 = system, 캐릭터 데이터 & 편집 가능 필드 = user
        assertEquals(PromptBlockRole.System, defaults.first { it.type == PromptBlockType.Text }.roleEnum)
        assertEquals(PromptBlockRole.User, defaults.first { it.type == PromptBlockType.FieldData }.roleEnum)
        assertEquals(PromptBlockRole.User, defaults.first { it.type == PromptBlockType.FieldSchema }.roleEnum)

        // Append a Bot prefill block and change References role to User -> verify persisted round-trip
        val prefillBlock = PromptPresetRepository.newBlockOf(
            type = PromptBlockType.Text,
            roleOverride = PromptBlockRole.Bot,
            nameOverride = "프리필",
        ).copy(text = "{\"message\": \"")
        val customBlocks = defaults.map { b ->
            if (b.type == PromptBlockType.References) b.copy(role = PromptBlockRole.User.wireValue) else b
        } + prefillBlock

        val addedId = repo.addPreset("커스텀 프리셋", customBlocks)
        repo.setActivePreset(addedId)
        assertEquals(addedId, repo.state.value.activePresetId)

        val savedBlocks = repo.state.value.activePreset!!.blocks
        assertEquals(PromptBlockRole.User, savedBlocks.first { it.type == PromptBlockType.References }.roleEnum)
        assertEquals(PromptBlockRole.Bot, savedBlocks.last().roleEnum)
        assertEquals("assistant", savedBlocks.last().effectiveRole)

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

        // 2) Bot prefill continuation
        val pPrefill = PromptPresetRepository.parseMainOutput(
            rawText = """프리필 이어쓰기 완료!","edits":[{"field":"name","op":"set","value":"나미"}]}""",
            prefill = """{"message": """ + "\"",
        )
        assertTrue(pPrefill.structured)
        assertEquals("프리필 이어쓰기 완료!", pPrefill.message)
        assertEquals(1, pPrefill.editsJson.size)
        assertEquals(
            "진행 중",
            PromptPresetRepository.extractStreamingMessage("진행 중", prefill = "{\"message\": \""),
        )

        // 3) Prose + trailing JSON block
        val p2 = PromptPresetRepository.parseMainOutput(
            "첫 메시지를 다듬었어요!\n\n```json\n{\"edits\":[{\"field\":\"firstMessage\",\"op\":\"set\",\"value\":\"안녕?\"}]}\n```",
        )
        assertTrue(p2.structured)
        assertEquals("첫 메시지를 다듬었어요!", p2.message)
        assertEquals(1, p2.editsJson.size)

        // 4) Streaming partial message extraction
        val partial = """{"message": "줄바꿈\n테스트 중"""
        assertEquals("줄바꿈\n테스트 중", PromptPresetRepository.extractStreamingMessage(partial))
    }

    @Test
    fun builtinPromptsOverridePlaceholderAndResetWork() = runTest {
        val dir = tempFolder.newFolder("builtin_test")
        val settingsRepo = SettingsRepository(File(dir, "settings.json"))
        val scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
        val repo = BuiltinPromptsRepository(settingsRepo, scope)

        // Sub-processor prompts must be permanently absent
        assertTrue(BuiltinPromptsCatalog.items.none { it.key.startsWith("sub.") || it.key.startsWith("jev.") || it.key.startsWith("schema.sub.") })

        assertEquals(0, repo.state.value.overriddenCount)
        assertEquals("Reply with the single word: OK", repo.get("test.prompt"))

        repo.set("test.prompt", "Say READY")
        assertTrue(repo.isOverridden("test.prompt"))
        assertEquals(1, repo.state.value.overriddenCount)
        assertEquals("Say READY", repo.get("test.prompt"))

        assertEquals(
            "Note: 중요 설정",
            repo.format("main.refNote", "note" to "중요 설정"),
        )

        repo.resetAll()
        assertFalse(repo.isOverridden("test.prompt"))
        assertEquals(0, repo.state.value.overriddenCount)
    }

    @Test
    fun backgroundWorkRepositoryPersistsSettingsAndNotifiesWhenHidden() = runTest {
        val dir = tempFolder.newFolder("bg_test")
        val settingsRepo = SettingsRepository(File(dir, "settings.json"))
        val vault = SecretVault(File(dir, "secrets.json"))
        val scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
        val repo = BackgroundWorkRepository(settingsRepo, vault, scope)

        assertTrue(repo.settings.value.foregroundService)
        assertFalse(repo.settings.value.keepAwake)
        assertTrue(repo.settings.value.notifyOnComplete)

        repo.setKeepAwake(true)
        repo.setForegroundService(false)
        assertTrue(repo.settings.value.keepAwake)
        assertFalse(repo.settings.value.foregroundService)
        assertEquals("", repo.getTavilyApiKey())

        var notifiedTitle: String? = null
        PlatformBridge.isAppVisible = { false }
        PlatformBridge.notifyWorkCompleted = { title, _ -> notifiedTitle = title }
        try {
            repo.startJob("job1", "이미지 생성", total = 4)
            repo.updateJob("job1", done = 2)
            assertEquals(1, repo.activeJobs.value.size)
            repo.finishJob("job1")
            assertEquals(0, repo.activeJobs.value.size)
            assertEquals("Nami next 작업이 끝났어요", notifiedTitle)
        } finally {
            PlatformBridge.isAppVisible = null
            PlatformBridge.notifyWorkCompleted = null
        }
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

    @Test
    fun risuToggleParserDetectsEvaluatesAndReplacesIfPureBlocks() {
        val sampleText = """
            {{#if_pure {{? {{getglobalvar::toggle_초점}}=3}}}}
            Focus: Auto
            {{/if_pure}}
            {{#if_pure {{getglobalvar::toggle_시간진행}}}}
            ## Autonomous Time Progression
            {{/if_pure}}
        """.trimIndent()
        val preset = JsonObject(
            mapOf(
                "name" to JsonPrimitive("테스트"),
                "customPromptTemplateToggle" to JsonPrimitive("초점=🎯 초점=select=User,Char,커스텀,알아서\n시간진행=시간진행"),
                "promptTemplate" to JsonArray(
                    listOf(
                        JsonObject(
                            mapOf(
                                "type" to JsonPrimitive("plain"),
                                "name" to JsonPrimitive("Session Config"),
                                "text" to JsonPrimitive(sampleText),
                            ),
                        ),
                    ),
                ),
            ),
        )

        val toggles = space.sgu.next.data.preset.RisuToggleParser.parseToggles(preset)
        assertEquals(2, toggles.size)
        assertEquals(listOf("User", "Char", "커스텀", "알아서"), toggles[0].options)

        val allMatches = space.sgu.next.data.preset.RisuToggleParser.scanAllMatches(preset)
        assertEquals(2, allMatches.size)

        val focusMatch = space.sgu.next.data.preset.RisuToggleParser.matchesForToggle(allMatches, "초점").single()
        assertFalse(space.sgu.next.data.preset.RisuToggleParser.evaluateCondition(focusMatch.condition, mapOf("초점" to 0)))
        assertTrue(space.sgu.next.data.preset.RisuToggleParser.evaluateCondition(focusMatch.condition, mapOf("초점" to 3)))

        val timeMatch = space.sgu.next.data.preset.RisuToggleParser.matchesForToggle(allMatches, "시간진행").single()
        assertFalse(space.sgu.next.data.preset.RisuToggleParser.evaluateCondition(timeMatch.condition, mapOf("시간진행" to 0)))
        assertTrue(space.sgu.next.data.preset.RisuToggleParser.evaluateCondition(timeMatch.condition, mapOf("시간진행" to 1)))

        val edited = space.sgu.next.data.preset.RisuToggleParser.replaceMatch(preset, timeMatch, "")
        assertEquals(1, space.sgu.next.data.preset.RisuToggleParser.scanAllMatches(edited).size)
    }
}
