package com.example.musicplayer.ui.playlists

// Context: Ordinary playlist overview and creation interactions.

import kotlinx.coroutines.launch
import com.example.musicplayer.ui.components.SortChipBar
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.activity.compose.BackHandler
import com.example.musicplayer.ui.components.collectWhileStarted
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.musicplayer.ui.dynamicplaylists.DynamicPlaylistViewModel
import com.example.musicplayer.ui.dynamicplaylists.RemotePlaylistSection

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlaylistsScreen(
    viewModel: PlaylistViewModel,
    remoteViewModel: DynamicPlaylistViewModel,
    onPlaylistClick: (Long) -> Unit,
    onRemotePlaylistClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val displayPreferences = remember(context) { context.getSharedPreferences("playlist_display_preferences", android.content.Context.MODE_PRIVATE) }
    var grid by rememberSaveable { mutableStateOf(displayPreferences.getBoolean("grid", false)) }
    val pagerState = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    val stateHolder = rememberSaveableStateHolder()
    val fontScale = LocalDensity.current.fontScale
    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Playlists", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                grid = !grid
                displayPreferences.edit().putBoolean("grid", grid).apply()
            }) { Text(if (grid) "List view" else "Grid view") }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            if (maxWidth >= (600 * fontScale.coerceAtLeast(1f)).dp) {
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        SectionTitle("Local")
                        stateHolder.SaveableStateProvider("local") {
                            LocalPlaylistSection(viewModel, onPlaylistClick, Modifier.weight(1f), grid = grid)
                        }
                    }
                    VerticalDivider()
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        SectionTitle("Remote")
                        stateHolder.SaveableStateProvider("remote") {
                            RemotePlaylistSection(remoteViewModel, onRemotePlaylistClick, Modifier.weight(1f), grid = grid)
                        }
                    }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    BackHandler(enabled = pagerState.currentPage == 1) { scope.launch { pagerState.animateScrollToPage(0) } }
                    PrimaryTabRow(selectedTabIndex = pagerState.currentPage) {
                        Tab(selected = pagerState.currentPage == 0, onClick = { scope.launch { pagerState.animateScrollToPage(0) } }, text = { Text("Local") })
                        Tab(selected = pagerState.currentPage == 1, onClick = { scope.launch { pagerState.animateScrollToPage(1) } }, text = { Text("Remote") })
                    }
                    HorizontalPager(state = pagerState, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
                        stateHolder.SaveableStateProvider(if (page == 0) "local" else "remote") {
                            if (page == 0) LocalPlaylistSection(viewModel, onPlaylistClick, Modifier.fillMaxSize(), grid = grid, active = pagerState.currentPage == 0)
                            else RemotePlaylistSection(remoteViewModel, onRemotePlaylistClick, Modifier.fillMaxSize(), grid = grid, active = pagerState.currentPage == 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalPlaylistSection(
    viewModel: PlaylistViewModel,
    onPlaylistClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    grid: Boolean = false,
    active: Boolean = true,
) {
    val playlists by viewModel.playlists.collectWhileStarted(emptyList())
    val message by viewModel.message.collectWhileStarted(null)
    val artwork by viewModel.playlistArtwork.collectWhileStarted(emptyMap())
    val prefs = LocalContext.current.getSharedPreferences("section_sort_preferences", android.content.Context.MODE_PRIVATE)
    var sort by rememberSaveable { mutableStateOf(prefs.getString("selected:playlists-local", "NAME") ?: "NAME") }
    var descending by rememberSaveable { mutableStateOf(prefs.getBoolean("direction:playlists-local", false)) }
    val displayed = remember(playlists, sort, descending) { sortLocalPlaylists(playlists, sort, descending) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selection by rememberSaveable { mutableStateOf<List<Long>>(emptyList()) }
    var deleteIds by rememberSaveable { mutableStateOf<List<Long>>(emptyList()) }
    fun clearSelection() { selecting = false; selection = emptyList() }
    fun toggle(id: Long) { selection = if (id in selection) selection - id else selection + id }
    BackHandler(enabled = active && selecting && deleteIds.isEmpty()) { clearSelection() }
    LaunchedEffect(active) { if (!active) clearSelection() }
    LaunchedEffect(playlists) { selection = selection.filter { id -> playlists.any { it.playlistId == id } } }
    val isRefreshing by viewModel.isRefreshing.collectWhileStarted(false)
    val snackbarHostState = remember { SnackbarHostState() }

    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var renameId by rememberSaveable { mutableStateOf<Long?>(null) }

    LaunchedEffect(message) {
        val msg = message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    Scaffold(modifier = modifier, snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selecting) {
                    TextButton(onClick = ::clearSelection) { Text("Close") }
                    TextButton(onClick = { selection = if (selection.size == playlists.size) emptyList() else playlists.map { it.playlistId } }) {
                        Text(if (selection.size == playlists.size) "Clear all" else "Select all")
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(enabled = selection.isNotEmpty(), onClick = { deleteIds = selection }) { Icon(Icons.Rounded.Delete, "Delete selected playlists") }
                } else {
                    if (playlists.isNotEmpty()) TextButton(onClick = { selecting = true }) { Text("Select") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { showCreateDialog = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Text("Create playlist")
                    }
                }
            }
            SortChipBar(
                sectionKey = "playlists-local",
                options = listOf("NAME" to "Name", "TRACK_COUNT" to "Song count", "RECENT" to "Recent", "LAST_MODIFIED" to "Last modified"),
                selectedKey = sort, descending = descending, onSelect = { sort = it },
                onToggleDirection = { descending = !descending; prefs.edit().putBoolean("direction:playlists-local", descending).apply() },
            )
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = viewModel::refreshPlaylists,
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyVerticalGrid(columns = if (grid) GridCells.Adaptive(156.dp) else GridCells.Fixed(1), contentPadding = PaddingValues(bottom = 16.dp), modifier = Modifier.fillMaxSize()) {
                    if (playlists.isEmpty()) {
                        item { Text("No local playlists yet", Modifier.padding(24.dp), style = MaterialTheme.typography.bodyMedium) }
                    }
                    items(displayed, key = { it.playlistId }) { playlist ->
                        PlaylistSummaryRow(
                            name = playlist.displayName,
                            trackCount = playlist.trackCount,
                            artwork = artwork[playlist.playlistId].orEmpty(),
                            grid = grid,
                            onClick = { if (selecting) toggle(playlist.playlistId) else onPlaylistClick(playlist.playlistId) },
                            onLongPress = { selecting = true; if (playlist.playlistId !in selection) selection = selection + playlist.playlistId },
                            selected = if (selecting) playlist.playlistId in selection else null,
                            trailingContent = {
                                if (selecting) Checkbox(checked = playlist.playlistId in selection, onCheckedChange = null)
                                else LocalPlaylistMenu(
                                    onRename = { renameId = playlist.playlistId },
                                    onDelete = { deleteIds = listOf(playlist.playlistId) },
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    if (deleteIds.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { deleteIds = emptyList() },
            title = { Text("Delete ${deleteIds.size} playlist(s)?") },
            text = { Text("Only the playlists and their memberships are removed. Your audio and video files are kept.") },
            confirmButton = { TextButton(onClick = { viewModel.deletePlaylists(deleteIds); deleteIds = emptyList(); clearSelection() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleteIds = emptyList() }) { Text("Cancel") } },
        )
    }

    if (showCreateDialog) {
        PlaylistNameDialog(
            title = "New Playlist",
            initialName = "",
            confirmLabel = "Create",
            onConfirm = { name ->
                viewModel.createPlaylist(name)
                showCreateDialog = false
            },
            onDismiss = { showCreateDialog = false },
        )
    }

    playlists.firstOrNull { it.playlistId == renameId }?.let { target ->
        PlaylistNameDialog(
            title = "Rename Playlist",
            initialName = target.name,
            confirmLabel = "Save",
            onConfirm = { newName ->
                viewModel.renamePlaylist(target.playlistId, newName)
                renameId = null
            },
            onDismiss = { renameId = null },
        )
    }
}

@Composable
private fun LocalPlaylistMenu(onRename: () -> Unit, onDelete: () -> Unit) {
    var menuExpanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menuExpanded = true }) {
            Icon(Icons.Rounded.MoreVert, contentDescription = "Playlist options")
        }
        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
            DropdownMenuItem(
                text = { Text("Rename") },
                leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                onClick = { menuExpanded = false; onRename() },
            )
            DropdownMenuItem(
                text = { Text("Delete") },
                leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                onClick = { menuExpanded = false; onDelete() },
            )
        }
    }
}

@Composable
private fun PlaylistNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initialName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Playlist name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text) },
                enabled = text.trim().isNotEmpty(),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
