package space.sgu.next.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.sgu.next.core.storage.SecretVault
import space.sgu.next.data.api.ApiCatalog
import space.sgu.next.data.api.ApiRepository
import space.sgu.next.data.api.ProviderPreset
import space.sgu.next.data.settings.SettingsRepository
import java.io.File

class ApiRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun vertexAndNovelAiCatalogsMatchUserSpec() {
        assertEquals(
            listOf("gemini-4-hydrogen", "gemini-4-neon", "gemini-4-argon", "gemini-4-carbon"),
            ApiCatalog.vertexModels.map { it.id },
        )
        assertEquals(
            listOf("nai-diffusion-5-full", "nai-diffusion-5-full-medium"),
            ApiCatalog.novelAiImageModels.map { it.id },
        )
    }

    @Test
    fun vertexServiceAccountJsonParserExtractsRequiredFields() {
        val sample = """{"type":"service_account","project_id":"proj-1","client_email":"bot@proj-1.iam.gserviceaccount.com","private_key":"-----BEGIN PRIVATE KEY-----\\nABC\\n-----END PRIVATE KEY-----\\n"}"""
        val parsed = ApiRepository.parseVertexServiceAccountJson(sample)
        assertNotNull(parsed)
        assertEquals("proj-1", parsed?.projectId)
        assertEquals("bot@proj-1.iam.gserviceaccount.com", parsed?.clientEmail)
        assertTrue(parsed?.privateKey.orEmpty().contains("\nABC\n"))

        assertNull(ApiRepository.parseVertexServiceAccountJson("""{"project_id":"only"}"""))
    }

    @Test
    fun providerModelAndProcessorLifecyclePersistsCleanly() = runTest {
        val dir = tempFolder.newFolder("api_test")
        val settingsRepo = SettingsRepository(File(dir, "settings.json"))
        val vault = SecretVault(File(dir, "secrets.json"))
        val repoScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
        val apiRepo = ApiRepository(settingsRepo, vault, repoScope)

        val vertexId = apiRepo.addProvider(ProviderPreset.Vertex)
        val naiId = apiRepo.addProvider(ProviderPreset.NovelAiImage)

        assertEquals(2, apiRepo.state.value.providers.size)
        val vertex = apiRepo.state.value.provider(vertexId)!!
        assertTrue(vertex.isVertex)
        assertTrue(vertex.stream)
        assertFalse(vertex.streamAtOnce)
        assertFalse(vertex.firstSystem)
        assertFalse(vertex.altRole)

        apiRepo.updateProviderFlags(
            providerId = vertexId,
            stream = true,
            streamAtOnce = true,
            firstSystem = true,
            altRole = true,
        )
        val updatedVertex = apiRepo.state.value.provider(vertexId)!!
        assertTrue(updatedVertex.streamAtOnce)
        assertTrue(updatedVertex.firstSystem)
        assertTrue(updatedVertex.altRole)

        val modelId = apiRepo.addModel(vertexId, "gemini-4-hydrogen", "Hydrogen")
        apiRepo.setProcessorField("main", "modelId", JsonPrimitive(modelId))
        apiRepo.setProcessorField("sub", "disabled", JsonPrimitive(true))

        assertEquals(modelId, apiRepo.state.value.processors.mainModelId)
        assertTrue(apiRepo.state.value.processors.subDisabled)

        // Removing provider removes its models and clears processor assignments
        apiRepo.removeProvider(vertexId)
        assertNull(apiRepo.state.value.provider(vertexId))
        assertTrue(apiRepo.state.value.models.isEmpty())
        assertNull(apiRepo.state.value.processors.mainModelId)
        assertNotNull(apiRepo.state.value.provider(naiId))
    }
}
