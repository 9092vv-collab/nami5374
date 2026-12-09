package space.sgu.next.ui.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import space.sgu.next.AppContainer
import space.sgu.next.ui.characters.CharactersTab
import space.sgu.next.ui.editor.CharacterEditorScreen
import space.sgu.next.ui.references.ReferencesTab
import space.sgu.next.ui.settings.BackgroundWorkScreen
import space.sgu.next.ui.settings.DriveBackupScreen
import space.sgu.next.ui.settings.ModelDetailScreen
import space.sgu.next.ui.settings.ModelsScreen
import space.sgu.next.ui.settings.ProcessorsScreen
import space.sgu.next.ui.settings.ProviderDetailScreen
import space.sgu.next.ui.settings.ProvidersScreen
import space.sgu.next.ui.settings.SettingsTab
import space.sgu.next.ui.system.ArtStyleScreen
import space.sgu.next.ui.system.BuiltinPromptsScreen
import space.sgu.next.ui.system.PromptPresetBlocksScreen
import space.sgu.next.ui.system.PromptPresetsScreen
import space.sgu.next.ui.system.RisuPresetEditorScreen
import space.sgu.next.ui.system.SystemTab
import space.sgu.next.ui.theme.NamiColors

enum class MainTab(
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
) {
    Characters("캐릭터", Icons.Outlined.People, Icons.Filled.People),
    System("시스템", Icons.Outlined.CollectionsBookmark, Icons.Filled.CollectionsBookmark),
    Settings("설정", Icons.Outlined.Settings, Icons.Filled.Settings),
}

private sealed interface AppRoute {
    data class CharacterEditor(val characterId: String) : AppRoute
    data object PromptPresets : AppRoute
    data class PromptPresetBlocks(val presetId: String) : AppRoute
    data object BuiltinPrompts : AppRoute
    data object RisuPresetEditor : AppRoute
    data object ArtStyle : AppRoute
    data object References : AppRoute
    data object RequestLogs : AppRoute
    data object VertexCredit : AppRoute
    data object BackgroundWork : AppRoute
    data object DriveBackup : AppRoute
    data object Processors : AppRoute
    data object Providers : AppRoute
    data class ProviderDetail(val providerId: String) : AppRoute
    data object Models : AppRoute
    data class ModelDetail(val modelId: String) : AppRoute
}

@Composable
fun MainShell(container: AppContainer) {
    val tabs = MainTab.entries
    var selectedIndex by rememberSaveable { mutableIntStateOf(0) }
    val backStack = remember { mutableStateListOf<AppRoute>() }

    fun push(route: AppRoute) {
        backStack.add(route)
    }

    fun replaceTop(route: AppRoute) {
        if (backStack.isNotEmpty()) {
            backStack[backStack.lastIndex] = route
        } else {
            backStack.add(route)
        }
    }

    fun pop() {
        if (backStack.isNotEmpty()) {
            backStack.removeAt(backStack.lastIndex)
        }
    }

    when (val current = backStack.lastOrNull()) {
        is AppRoute.CharacterEditor -> {
            CharacterEditorScreen(
                characterId = current.characterId,
                repository = container.characterRepository,
                imageGenRepository = container.imageGenRepository,
                imageTemplateRepository = container.imageTemplateRepository,
                savedImageCharacterRepository = container.savedImageCharacterRepository,
                artStyleRepository = container.artStyleRepository,
                workshopRepository = container.workshopRepository,
                apiRepository = container.apiRepository,
                promptPresetRepository = container.promptPresetRepository,
                referenceRepository = container.referenceRepository,
                thumbnailCache = container.thumbnailCache,
                onOpenCharacter = { newId -> replaceTop(AppRoute.CharacterEditor(newId)) },
                onBack = ::pop,
            )
            return
        }
        is AppRoute.PromptPresets -> {
            PromptPresetsScreen(
                repository = container.promptPresetRepository,
                onOpenBlocks = { id -> push(AppRoute.PromptPresetBlocks(id)) },
                onBack = ::pop,
            )
            return
        }
        is AppRoute.PromptPresetBlocks -> {
            PromptPresetBlocksScreen(
                presetId = current.presetId,
                repository = container.promptPresetRepository,
                builtinPromptsRepository = container.builtinPromptsRepository,
                onBack = ::pop,
            )
            return
        }
        is AppRoute.BuiltinPrompts -> {
            BuiltinPromptsScreen(
                repository = container.builtinPromptsRepository,
                onBack = ::pop,
            )
            return
        }
        is AppRoute.RisuPresetEditor -> {
            RisuPresetEditorScreen(onBack = ::pop)
            return
        }
        is AppRoute.ArtStyle -> {
            ArtStyleScreen(
                artStyleRepository = container.artStyleRepository,
                apiRepository = container.apiRepository,
                onOpenProviders = { push(AppRoute.Providers) },
                onBack = ::pop,
            )
            return
        }
        is AppRoute.References -> {
            ReferencesTab(
                repository = container.referenceRepository,
                onBack = ::pop,
            )
            return
        }
        is AppRoute.RequestLogs -> {
            space.sgu.next.ui.settings.RequestLogsScreen(
                repository = container.requestLogRepository,
                onBack = ::pop,
            )
            return
        }
        is AppRoute.VertexCredit -> {
            space.sgu.next.ui.settings.VertexCreditScreen(
                billingRepository = container.vertexBillingRepository,
                apiRepository = container.apiRepository,
                onBack = ::pop,
            )
            return
        }
        is AppRoute.BackgroundWork -> {
            BackgroundWorkScreen(
                repository = container.backgroundWorkRepository,
                onBack = ::pop,
            )
            return
        }
        is AppRoute.DriveBackup -> {
            DriveBackupScreen(
                driveService = container.googleDriveService,
                backupRepository = container.backupRepository,
                onBack = ::pop,
            )
            return
        }
        is AppRoute.Processors -> {
            ProcessorsScreen(
                apiRepository = container.apiRepository,
                onOpenProviders = { push(AppRoute.Providers) },
                onOpenModels = { push(AppRoute.Models) },
                onBack = ::pop,
            )
            return
        }
        is AppRoute.Providers -> {
            ProvidersScreen(
                apiRepository = container.apiRepository,
                onOpenProvider = { id -> push(AppRoute.ProviderDetail(id)) },
                onBack = ::pop,
            )
            return
        }
        is AppRoute.ProviderDetail -> {
            ProviderDetailScreen(
                providerId = current.providerId,
                apiRepository = container.apiRepository,
                connectionClient = container.apiConnectionClient,
                onOpenModel = { mid -> push(AppRoute.ModelDetail(mid)) },
                onBack = ::pop,
            )
            return
        }
        is AppRoute.Models -> {
            ModelsScreen(
                apiRepository = container.apiRepository,
                onOpenModel = { mid -> push(AppRoute.ModelDetail(mid)) },
                onOpenProviders = { push(AppRoute.Providers) },
                onBack = ::pop,
            )
            return
        }
        is AppRoute.ModelDetail -> {
            ModelDetailScreen(
                modelId = current.modelId,
                apiRepository = container.apiRepository,
                connectionClient = container.apiConnectionClient,
                testPrompt = { container.builtinPromptsRepository.get("test.prompt") },
                onBack = ::pop,
            )
            return
        }
        null -> Unit
    }

    val selectedTab = tabs[selectedIndex.coerceIn(0, tabs.lastIndex)]
    val isWide = LocalConfiguration.current.screenWidthDp >= 600

    val tabContent: @Composable () -> Unit = {
        when (selectedTab) {
            MainTab.Characters -> CharactersTab(
                repository = container.characterRepository,
                settingsRepository = container.settingsRepository,
                thumbnailCache = container.thumbnailCache,
                onSelectCharacter = { id -> push(AppRoute.CharacterEditor(id)) },
            )
            MainTab.System -> SystemTab(
                promptPresetRepository = container.promptPresetRepository,
                builtinPromptsRepository = container.builtinPromptsRepository,
                artStyleRepository = container.artStyleRepository,
                referenceRepository = container.referenceRepository,
                onOpenPromptPresets = { push(AppRoute.PromptPresets) },
                onOpenBuiltinPrompts = { push(AppRoute.BuiltinPrompts) },
                onOpenRisuPresetEditor = { push(AppRoute.RisuPresetEditor) },
                onOpenArtStyle = { push(AppRoute.ArtStyle) },
                onOpenReferences = { push(AppRoute.References) },
            )
            MainTab.Settings -> SettingsTab(
                filesDir = container.filesDir,
                characterRepository = container.characterRepository,
                referenceRepository = container.referenceRepository,
                settingsRepository = container.settingsRepository,
                apiRepository = container.apiRepository,
                backgroundWorkRepository = container.backgroundWorkRepository,
                requestLogRepository = container.requestLogRepository,
                vertexBillingRepository = container.vertexBillingRepository,
                secretVault = container.secretVault,
                googleDriveService = container.googleDriveService,
                onOpenProcessors = { push(AppRoute.Processors) },
                onOpenProviders = { push(AppRoute.Providers) },
                onOpenModels = { push(AppRoute.Models) },
                onOpenRequestLogs = { push(AppRoute.RequestLogs) },
                onOpenVertexCredit = { push(AppRoute.VertexCredit) },
                onOpenBackgroundWork = { push(AppRoute.BackgroundWork) },
                onOpenDriveBackup = { push(AppRoute.DriveBackup) },
            )
        }
    }

    if (isWide) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(NamiColors.Bg),
        ) {
            NavigationRail(containerColor = NamiColors.SurfaceMuted) {
                tabs.forEachIndexed { index, tab ->
                    val selected = selectedIndex == index
                    NavigationRailItem(
                        selected = selected,
                        onClick = { selectedIndex = index },
                        icon = {
                            Icon(
                                imageVector = if (selected) tab.selectedIcon else tab.icon,
                                contentDescription = tab.label,
                            )
                        },
                        label = { Text(tab.label) },
                        colors = NavigationRailItemDefaults.colors(
                            selectedIconColor = NamiColors.Ink,
                            selectedTextColor = NamiColors.Ink,
                            unselectedIconColor = NamiColors.Sub,
                            unselectedTextColor = NamiColors.Sub,
                            indicatorColor = NamiColors.Pill,
                        ),
                    )
                }
            }
            VerticalDivider(color = NamiColors.Line)
            Box(modifier = Modifier.weight(1f)) {
                tabContent()
            }
        }
    } else {
        Scaffold(
            containerColor = NamiColors.Bg,
            bottomBar = {
                Column {
                    HorizontalDivider(color = NamiColors.Line)
                    NavigationBar(containerColor = NamiColors.Bg) {
                        tabs.forEachIndexed { index, tab ->
                            val selected = selectedIndex == index
                            NavigationBarItem(
                                selected = selected,
                                onClick = { selectedIndex = index },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.icon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = NamiColors.Ink,
                                    selectedTextColor = NamiColors.Ink,
                                    unselectedIconColor = NamiColors.Sub,
                                    unselectedTextColor = NamiColors.Sub,
                                    indicatorColor = NamiColors.Pill,
                                ),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding),
            ) {
                tabContent()
            }
        }
    }
}
