package space.sgu.next.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.sgu.next.data.settings.SettingsRepository
import space.sgu.next.data.style.ArtStyleConfig
import space.sgu.next.data.style.ArtStyleRepository
import java.io.File

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ArtStyleRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun readsLegacyArtStylesWrapperAndPersistsUpdates() = runTest {
        val dir = tempFolder.newFolder("style_test")
        val settingsFile = File(dir, "settings.json").apply {
            writeText("""{"imageStyle":{"model":"nai-diffusion-5-full-medium","steps":25,"guidance":4.5,"prompt":"anime style","quality":"masterpiece"}}""")
        }
        val libFile = File(dir, "art-styles.json").apply {
            writeText(
                """{"items":[{"id":"sty_1","name":"수채화","favorite":true,"data":{"model name":"nai-diffusion-5-full","Steps":28,"Prompt Guidance":5,"Prompt Guidance Rescale":0,"Sampler":"k_euler_ancestral","Art style prompt":"watercolor","Art style negative":"bad","Quality tags":"best quality"}}]}""",
            )
        }

        val settingsRepo = SettingsRepository(settingsFile).apply { load() }
        val scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
        val repo = ArtStyleRepository(libFile, settingsRepo, scope)
        repo.refresh()

        assertEquals(ArtStyleConfig.MODEL_V5_MEDIUM, repo.currentStyle.value.model)
        assertTrue(repo.currentStyle.value.isV5Medium)
        assertEquals(25, repo.currentStyle.value.steps)
        assertEquals(1, repo.library.value.presets.size)
        assertEquals("수채화", repo.library.value.presets[0].name)
        assertTrue(repo.library.value.presets[0].favorite)

        // Apply saved preset -> updates current imageStyle cleanly
        repo.applyPreset("sty_1")
        assertEquals(ArtStyleConfig.MODEL_V5_FULL, repo.currentStyle.value.model)
        assertEquals("watercolor", repo.currentStyle.value.prompt)

        // Save new preset -> stored in legacy {"items":[...]} format
        repo.savePresetAs("셀식", repo.currentStyle.value.copy(prompt = "cel shading"))
        assertEquals(2, repo.library.value.presets.size)
        assertTrue(libFile.readText().contains("\"items\""))
    }
}
