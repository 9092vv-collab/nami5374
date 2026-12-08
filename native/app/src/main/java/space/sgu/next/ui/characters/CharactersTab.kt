package space.sgu.next.ui.characters

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import space.sgu.next.core.media.ThumbnailCache
import space.sgu.next.core.platform.PlatformBridge
import space.sgu.next.data.character.CharacterRepository
import space.sgu.next.data.character.CharacterSummary
import space.sgu.next.data.settings.SettingsRepository
import space.sgu.next.ui.components.EmptyPlaceholder
import space.sgu.next.ui.components.LocalThumbnail
import space.sgu.next.ui.components.NamiTopBar
import space.sgu.next.ui.theme.NamiColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CharactersTab(
    repository: CharacterRepository,
    settingsRepository: SettingsRepository,
    thumbnailCache: ThumbnailCache,
    onSelectCharacter: (String) -> Unit,
) {
    val state by repository.state.collectAsState()
    val settingsSummary by settingsRepository.summary.collectAsState()
    val scope = rememberCoroutineScope()

    var query by rememberSaveable { mutableStateOf("") }
    var activeFolder by rememberSaveable { mutableStateOf<String?>(null) }
    var newFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var deleteFolderTarget by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }

    val validFolder = activeFolder?.takeIf { it in state.folders }
    val searching = query.isNotBlank()
    BackHandler(enabled = validFolder != null && !searching) {
        activeFolder = null
    }

    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior(rememberTopAppBarState())

    Scaffold(
        containerColor = NamiColors.Bg,
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            NamiTopBar(
                title = "캐릭터",
                subtitle = if (state.items.isEmpty()) "Nami next" else "총 ${state.items.size}개",
                scrollBehavior = scrollBehavior,
                actions = {
                    IconButton(onClick = { newFolderName = ""; newFolderDialog = true }) {
                        Icon(Icons.Outlined.CreateNewFolder, contentDescription = "폴더 추가", tint = NamiColors.Ink)
                    }
                    if (PlatformBridge.pickFileToOpen != null) {
                        IconButton(
                            enabled = !importing,
                            onClick = {
                                PlatformBridge.pickFileToOpen?.invoke("캐릭터 카드 가져오기 (CHARX · PNG · JSON)", "*.charx;*.png;*.json;*.zip") { file ->
                                    if (file == null) return@invoke
                                    importing = true
                                    statusMessage = "카드를 가져오는 중…"
                                    scope.launch {
                                        runCatching { repository.importCardFile(file) }
                                            .onSuccess { newId ->
                                                statusMessage = null
                                                onSelectCharacter(newId)
                                            }
                                            .onFailure { t ->
                                                statusMessage = "가져오기 실패: ${t.message}"
                                            }
                                        importing = false
                                    }
                                }
                            },
                        ) {
                            Icon(Icons.Outlined.FileUpload, contentDescription = "카드 가져오기", tint = NamiColors.Ink)
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    scope.launch {
                        val id = repository.createCharacter(
                            defaultCreator = settingsSummary.creatorName,
                            folder = validFolder,
                        )
                        onSelectCharacter(id)
                    }
                },
                containerColor = NamiColors.Ink,
                contentColor = Color.White,
                shape = RoundedCornerShape(50),
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("새 캐릭터")
            }
        },
    ) { pad ->
        if (state.loading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = pad.calculateTopPadding()),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = NamiColors.Ink)
            }
            return@Scaffold
        }

        val visibleItems = state.items.filter { item ->
            if (searching) {
                item.name.contains(query, ignoreCase = true) ||
                    item.creator.contains(query, ignoreCase = true)
            } else {
                item.folder?.takeIf { it in state.folders } == validFolder
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier
                .fillMaxSize()
                .padding(top = pad.calculateTopPadding()),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "search", span = { GridItemSpan(maxLineSpan) }) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("이름 또는 제작자 검색", color = NamiColors.Sub) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = NamiColors.Sub) },
                    singleLine = true,
                    shape = RoundedCornerShape(50),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = NamiColors.Card,
                        focusedContainerColor = NamiColors.Card,
                        unfocusedBorderColor = NamiColors.Line,
                        focusedBorderColor = NamiColors.Ink,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                )
            }

            if (!statusMessage.isNullOrBlank()) {
                item(key = "status", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = statusMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = NamiColors.Danger,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }

            if (validFolder != null && !searching) {
                item(key = "folder_header", span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        IconButton(onClick = { activeFolder = null }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "폴더 밖으로")
                        }
                        Icon(Icons.Outlined.Folder, contentDescription = null, tint = NamiColors.Sub)
                        Text(
                            text = "  $validFolder · ${visibleItems.size}개",
                            style = MaterialTheme.typography.titleMedium,
                            color = NamiColors.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { deleteFolderTarget = validFolder }) {
                            Text("폴더 삭제", color = NamiColors.Sub)
                        }
                    }
                }
            }

            if (state.items.isEmpty()) {
                item(key = "empty_all", span = { GridItemSpan(maxLineSpan) }) {
                    EmptyPlaceholder(
                        icon = Icons.Filled.AutoAwesome,
                        title = "아직 캐릭터가 없어요",
                        description = "오른쪽 아래 '+ 새 캐릭터'로 만들거나 위쪽 가져오기 버튼으로 CHARX · PNG · JSON 카드를 불러오세요.",
                    )
                }
            } else if (visibleItems.isEmpty() && (searching || validFolder != null)) {
                item(key = "empty_filtered", span = { GridItemSpan(maxLineSpan) }) {
                    EmptyPlaceholder(
                        icon = Icons.Outlined.Search,
                        title = if (searching) "찾는 캐릭터가 없어요" else "폴더가 비어 있어요",
                        description = if (searching) "다른 검색어로 확인해 보세요." else "이 폴더에 들어 있는 캐릭터가 없습니다.",
                    )
                }
            }

            if (validFolder == null && !searching) {
                items(state.folders, key = { "folder:$it" }) { folderName ->
                    val count = state.items.count { it.folder == folderName }
                    FolderGridTile(
                        name = folderName,
                        count = count,
                        onClick = { activeFolder = folderName },
                    )
                }
            }

            items(visibleItems, key = { it.id }) { character ->
                CharacterGridTile(
                    character = character,
                    thumbnailCache = thumbnailCache,
                    onClick = { onSelectCharacter(character.id) },
                )
            }
        }
    }

    if (newFolderDialog) {
        AlertDialog(
            onDismissRequest = { newFolderDialog = false },
            containerColor = NamiColors.Card,
            title = { Text("폴더 추가") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    placeholder = { Text("폴더 이름", color = NamiColors.Sub) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedBorderColor = NamiColors.Line,
                        focusedBorderColor = NamiColors.Ink,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newFolderName.isNotBlank(),
                    onClick = {
                        val name = newFolderName.trim()
                        newFolderDialog = false
                        scope.launch { repository.addFolder(name) }
                    },
                ) { Text("추가", color = NamiColors.Ink) }
            },
            dismissButton = {
                TextButton(onClick = { newFolderDialog = false }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }

    deleteFolderTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteFolderTarget = null },
            containerColor = NamiColors.Card,
            title = { Text("폴더 삭제") },
            text = { Text("'$target' 폴더를 삭제할까요? 안에 있는 캐릭터들은 삭제되지 않고 폴더 밖으로 이동합니다.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteFolderTarget = null
                        activeFolder = null
                        scope.launch { repository.deleteFolder(target) }
                    },
                ) { Text("삭제", color = NamiColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { deleteFolderTarget = null }) { Text("취소", color = NamiColors.Sub) }
            },
        )
    }
}

@Composable
private fun FolderGridTile(
    name: String,
    count: Int,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(832f / 1216f)
                .clip(shape)
                .background(NamiColors.SurfaceMuted)
                .border(1.dp, NamiColors.Line, shape),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Outlined.Folder,
                    contentDescription = null,
                    tint = NamiColors.Ink,
                    modifier = Modifier.size(32.dp),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${count}개",
                    style = MaterialTheme.typography.bodySmall,
                    color = NamiColors.Sub,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.bodyMedium,
            color = NamiColors.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CharacterGridTile(
    character: CharacterSummary,
    thumbnailCache: ThumbnailCache,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick),
    ) {
        LocalThumbnail(
            file = character.iconFile,
            cache = thumbnailCache,
            stamp = character.iconStamp,
            alignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(832f / 1216f)
                .clip(shape)
                .border(1.dp, NamiColors.Line, shape),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = character.name,
            style = MaterialTheme.typography.bodyMedium,
            color = NamiColors.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (character.creator.isNotBlank()) {
            Text(
                text = character.creator,
                style = MaterialTheme.typography.bodySmall,
                color = NamiColors.Sub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
