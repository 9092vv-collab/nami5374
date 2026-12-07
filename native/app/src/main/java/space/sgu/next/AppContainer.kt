package space.sgu.next

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import space.sgu.next.core.media.ThumbnailCache
import space.sgu.next.core.storage.SecretVault
import space.sgu.next.data.api.ApiConnectionClient
import space.sgu.next.data.api.ApiRepository
import space.sgu.next.data.background.BackgroundWorkRepository
import space.sgu.next.data.backup.BackupRepository
import space.sgu.next.data.character.CharacterRepository
import space.sgu.next.data.drive.GoogleDriveService
import space.sgu.next.data.image.CharBlockDefaultsRepository
import space.sgu.next.data.image.ImageGenRepository
import space.sgu.next.data.image.ImageTemplateRepository
import space.sgu.next.data.image.NovelAiImageClient
import space.sgu.next.data.image.SavedImageCharacterRepository
import space.sgu.next.data.preset.BuiltinPromptsRepository
import space.sgu.next.data.preset.PromptPresetRepository
import space.sgu.next.data.reference.ReferenceRepository
import space.sgu.next.data.settings.SettingsRepository
import space.sgu.next.data.style.ArtStyleRepository
import space.sgu.next.data.workshop.RequestLogRepository
import java.io.File

/**
 * Application-scoped dependency container shared by Android and Desktop builds.
 */
class AppContainer(
    val filesDir: File,
    val secretVault: SecretVault = SecretVault(File(filesDir, "secrets.json")),
) {
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val thumbnailCache: ThumbnailCache = ThumbnailCache()
    val characterRepository: CharacterRepository = CharacterRepository(File(filesDir, "characters"))
    val referenceRepository: ReferenceRepository = ReferenceRepository(File(filesDir, "references"))
    val settingsRepository: SettingsRepository = SettingsRepository(File(filesDir, "settings.json"))
    val promptPresetRepository: PromptPresetRepository = PromptPresetRepository(
        settingsRepository = settingsRepository,
        scope = appScope,
    )
    val builtinPromptsRepository: BuiltinPromptsRepository = BuiltinPromptsRepository(
        settingsRepository = settingsRepository,
        scope = appScope,
    )
    val backgroundWorkRepository: BackgroundWorkRepository = BackgroundWorkRepository(
        settingsRepository = settingsRepository,
        secretVault = secretVault,
        scope = appScope,
    )
    val artStyleRepository: ArtStyleRepository = ArtStyleRepository(
        libraryFile = File(File(filesDir, "settings"), "art-styles.json"),
        settingsRepository = settingsRepository,
        scope = appScope,
    )
    val apiRepository: ApiRepository = ApiRepository(
        settingsRepository = settingsRepository,
        secretVault = secretVault,
        scope = appScope,
    )
    val novelAiImageClient: NovelAiImageClient = NovelAiImageClient(apiRepository, secretVault)
    val charBlockDefaultsRepository: CharBlockDefaultsRepository = CharBlockDefaultsRepository(
        file = File(File(filesDir, "settings"), "char-block-defaults.json"),
    )
    val savedImageCharacterRepository: SavedImageCharacterRepository = SavedImageCharacterRepository(
        file = File(File(filesDir, "settings"), "saved-image-characters.json"),
    )
    val imageTemplateRepository: ImageTemplateRepository = ImageTemplateRepository(
        libraryFile = File(File(filesDir, "settings"), "image-templates.json"),
    )
    val imageGenRepository: ImageGenRepository = ImageGenRepository(
        charactersRoot = File(filesDir, "characters"),
        novelAiClient = novelAiImageClient,
        artStyleRepository = artStyleRepository,
        backgroundWorkRepository = backgroundWorkRepository,
        scope = appScope,
    )
    val requestLogRepository: RequestLogRepository = RequestLogRepository(
        file = File(File(filesDir, "logs"), "request-logs.json"),
    )
    val apiConnectionClient: ApiConnectionClient = ApiConnectionClient(secretVault)
    val vertexChatClient: space.sgu.next.data.workshop.VertexChatClient =
        space.sgu.next.data.workshop.VertexChatClient(apiConnectionClient)
    val workshopRepository: space.sgu.next.data.workshop.WorkshopRepository =
        space.sgu.next.data.workshop.WorkshopRepository(
            charactersRoot = File(filesDir, "characters"),
            characterRepository = characterRepository,
            imageGenRepository = imageGenRepository,
            referenceRepository = referenceRepository,
            settingsRepository = settingsRepository,
            apiRepository = apiRepository,
            promptPresetRepository = promptPresetRepository,
            builtinPromptsRepository = builtinPromptsRepository,
            artStyleRepository = artStyleRepository,
            backgroundWorkRepository = backgroundWorkRepository,
            vertexChatClient = vertexChatClient,
            scope = appScope,
            requestLogRepository = requestLogRepository,
        )
    val backupRepository: BackupRepository = BackupRepository(
        filesDir = filesDir,
        characterRepository = characterRepository,
        referenceRepository = referenceRepository,
        settingsRepository = settingsRepository,
        secretVault = secretVault,
    )
    val googleDriveService: GoogleDriveService = GoogleDriveService(
        secretVault = secretVault,
        backupRepository = backupRepository,
    )

    /** Loads existing user data in read-only mode on startup. Never overwrites existing files. */
    fun preloadReadOnly() {
        appScope.launch { characterRepository.refresh() }
        appScope.launch { referenceRepository.refresh() }
        appScope.launch { settingsRepository.load() }
        appScope.launch { artStyleRepository.refresh() }
        appScope.launch { charBlockDefaultsRepository.refresh() }
        appScope.launch { savedImageCharacterRepository.refresh() }
        appScope.launch { imageTemplateRepository.refresh() }
        appScope.launch { requestLogRepository.refresh() }
        appScope.launch { secretVault.loadIfNeeded() }
        appScope.launch { googleDriveService.refreshState() }
    }
}
