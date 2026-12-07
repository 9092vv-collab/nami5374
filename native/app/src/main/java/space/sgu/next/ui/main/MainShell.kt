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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import space.sgu.next.AppContainer
import space.sgu.next.ui.characters.CharactersTab
import space.sgu.next.ui.references.ReferencesTab
import space.sgu.next.ui.settings.DriveBackupScreen
import space.sgu.next.ui.settings.SettingsTab
import space.sgu.next.ui.theme.NamiColors

enum class MainTab(
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
) {
    Characters("캐릭터", Icons.Outlined.People, Icons.Filled.People),
    References("참고자료", Icons.Outlined.CollectionsBookmark, Icons.Filled.CollectionsBookmark),
    Settings("설정", Icons.Outlined.Settings, Icons.Filled.Settings),
}

private enum class SubScreen {
    DriveBackup,
}

@Composable
fun MainShell(container: AppContainer) {
    val tabs = MainTab.entries
    var selectedIndex by rememberSaveable { mutableIntStateOf(0) }
    var activeSubScreen by rememberSaveable { mutableStateOf<SubScreen?>(null) }

    when (activeSubScreen) {
        SubScreen.DriveBackup -> {
            DriveBackupScreen(
                driveService = container.googleDriveService,
                backupRepository = container.backupRepository,
                onBack = { activeSubScreen = null },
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
                thumbnailCache = container.thumbnailCache,
            )
            MainTab.References -> ReferencesTab(
                repository = container.referenceRepository,
            )
            MainTab.Settings -> SettingsTab(
                filesDir = container.filesDir,
                characterRepository = container.characterRepository,
                referenceRepository = container.referenceRepository,
                settingsRepository = container.settingsRepository,
                secretVault = container.secretVault,
                googleDriveService = container.googleDriveService,
                onOpenDriveBackup = { activeSubScreen = SubScreen.DriveBackup },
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
