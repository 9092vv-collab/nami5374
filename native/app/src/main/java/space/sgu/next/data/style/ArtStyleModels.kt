package space.sgu.next.data.style

data class ArtStyleConfig(
    val providerId: String? = null,
    val model: String = DEFAULT_MODEL,
    val steps: Int = 28,
    val guidance: Double = 5.0,
    val rescale: Double = 0.0,
    val sampler: String = DEFAULT_SAMPLER,
    val prompt: String = "",
    val negative: String = DEFAULT_NEGATIVE,
    val quality: String = DEFAULT_QUALITY,
) {
    val isV5Medium: Boolean get() = model == MODEL_V5_MEDIUM

    companion object {
        const val MODEL_V5_FULL = "nai-diffusion-5-full"
        const val MODEL_V5_MEDIUM = "nai-diffusion-5-full-medium"
        const val DEFAULT_MODEL = MODEL_V5_FULL
        const val DEFAULT_SAMPLER = "k_euler_ancestral"
        const val DEFAULT_NEGATIVE =
            "nsfw, lowres, artistic error, film grain, scan artifacts, worst quality, bad quality, jpeg artifacts, very displeasing, chromatic aberration, dithering, halftone, screentone, multiple views, logo, too many watermarks, negative space, blank page"
        const val DEFAULT_QUALITY = "very aesthetic, masterpiece, no text"

        val samplers: List<Pair<String, String>> = listOf(
            "k_euler" to "Euler",
            "k_euler_ancestral" to "Euler Ancestral",
            "k_dpmpp_2s_ancestral" to "DPM++ 2S Ancestral",
            "k_dpmpp_2m" to "DPM++ 2M",
            "k_dpmpp_sde" to "DPM++ SDE",
            "k_dpmpp_2m_sde" to "DPM++ 2M SDE",
        )

        fun samplerLabel(id: String): String =
            samplers.firstOrNull { it.first == id }?.second ?: id
    }
}

data class SavedArtStyle(
    val id: String,
    val name: String,
    val favorite: Boolean,
    val style: ArtStyleConfig,
)

data class ArtStyleLibraryState(
    val loading: Boolean = true,
    val presets: List<SavedArtStyle> = emptyList(),
)
