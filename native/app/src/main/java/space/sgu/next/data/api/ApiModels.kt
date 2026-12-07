package space.sgu.next.data.api

enum class ProviderPreset(
    val id: String,
    val displayName: String,
    val format: String,
    val baseUrl: String,
    val auth: String,
    val isImage: Boolean,
) {
    Vertex(
        id = "vertex",
        displayName = "Vertex AI",
        format = "gemini",
        baseUrl = "https://aiplatform.googleapis.com/v1/publishers/google",
        auth = "vertex-sa",
        isImage = false,
    ),
    NovelAiImage(
        id = "novelai-image",
        displayName = "NovelAI",
        format = "novelai-image",
        baseUrl = "https://image.novelai.net",
        auth = "bearer",
        isImage = true,
    );

    companion object {
        fun fromId(id: String): ProviderPreset? = entries.firstOrNull { it.id == id }
    }
}

data class ModelCatalogItem(
    val id: String,
    val label: String,
)

object ApiCatalog {
    /** Supported Vertex AI models (user-specified 4 models). */
    val vertexModels: List<ModelCatalogItem> = listOf(
        ModelCatalogItem("gemini-4-hydrogen", "Hydrogen"),
        ModelCatalogItem("gemini-4-neon", "Neon"),
        ModelCatalogItem("gemini-4-argon", "Argon"),
        ModelCatalogItem("gemini-4-carbon", "Carbon"),
    )

    /** Supported NovelAI image models (user-specified 2 models). */
    val novelAiImageModels: List<ModelCatalogItem> = listOf(
        ModelCatalogItem("nai-diffusion-5-full", "V5 Full"),
        ModelCatalogItem("nai-diffusion-5-full-medium", "V5 Full Medium (V5M)"),
    )

    val vertexLocations: List<String> = listOf(
        "global",
        "us-central1",
        "us-east5",
        "europe-west4",
        "asia-northeast1",
    )

    fun vertexLabel(modelId: String): String =
        vertexModels.firstOrNull { it.id == modelId }?.label ?: modelId
}

data class VertexServiceAccount(
    val projectId: String,
    val clientEmail: String,
    val privateKey: String,
)

data class ProviderConfig(
    val id: String,
    val name: String,
    val preset: String,
    val format: String,
    val baseUrl: String,
    val auth: String,
    val keyId: String?,
    val keyHint: String?,
    val vertexProjectId: String,
    val vertexClientEmail: String,
    val vertexLocation: String,
    val stream: Boolean,
    val streamAtOnce: Boolean,
    val firstSystem: Boolean,
    val altRole: Boolean,
) {
    val isVertex: Boolean get() = preset == ProviderPreset.Vertex.id || auth == ProviderPreset.Vertex.auth
    val isNovelAiImage: Boolean get() = preset == ProviderPreset.NovelAiImage.id || format == ProviderPreset.NovelAiImage.format
    val hasCredential: Boolean
        get() = if (isVertex) {
            !keyId.isNullOrBlank() && vertexProjectId.isNotBlank() && vertexClientEmail.isNotBlank()
        } else {
            !keyId.isNullOrBlank()
        }
}

data class ModelConfig(
    val id: String,
    val providerId: String,
    val modelId: String,
    val name: String,
    val maxContext: Int,
    val maxTokens: Int,
    val temperature: Double?,
    val topP: Double?,
    val topK: Int?,
    val frequencyPenalty: Double?,
    val presencePenalty: Double?,
    val thinkingEnabled: Boolean,
    val thinkingBudget: Int?,
    val thinkingEffort: String?,
    val structuredOutput: String,
)

data class ProcessorConfig(
    val mainModelId: String? = null,
    val mainFallbackModelId: String? = null,
    val subDisabled: Boolean = false,
    val subModelId: String? = null,
    val subFallbackModelId: String? = null,
    val subChatRange: Int = 2,
    val requestTimeoutMs: Long = 180_000L,
    val retries: Int = 2,
)

data class ApiSettingsState(
    val providers: List<ProviderConfig> = emptyList(),
    val models: List<ModelConfig> = emptyList(),
    val processors: ProcessorConfig = ProcessorConfig(),
) {
    fun provider(id: String?): ProviderConfig? = if (id.isNullOrBlank()) null else providers.firstOrNull { it.id == id }
    fun model(id: String?): ModelConfig? = if (id.isNullOrBlank()) null else models.firstOrNull { it.id == id }
    fun modelsForProvider(providerId: String): List<ModelConfig> = models.filter { it.providerId == providerId }
    fun chatModels(): List<ModelConfig> = models.filter { m -> provider(m.providerId)?.isNovelAiImage != true }
}

data class ConnectionCheckResult(
    val ok: Boolean,
    val message: String,
    val elapsedMs: Long = 0L,
)
