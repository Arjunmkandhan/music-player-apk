package com.example.musicplayer.ui.songs

// Context: Local audio list, search, selection and playback actions.

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.activity.compose.BackHandler
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import com.example.musicplayer.ui.components.SortChipBar
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.flow.SharedFlow
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.data.local.entity.PlaylistModel
import com.example.musicplayer.player.PlayerController
import com.example.musicplayer.ui.components.EqualizerIndicator
import com.example.musicplayer.ui.components.FastScroller
import com.example.musicplayer.ui.components.LocalMediaArtwork
import com.example.musicplayer.ui.components.formatDurationMs
import java.io.File

/**
 * Audio library screen with live search, multi-criteria sorting, and track actions.
 * Folder discovery and drill-down live in the dedicated Browse destination.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongsScreen(
    viewModel: SongsViewModel,
    playerController: PlayerController,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val currentPlaying by playerController.currentMediaItem.collectAsStateWithLifecycle()
    val isPlaying by playerController.isPlaying.collectAsStateWithLifecycle()
    val sortPreferences = LocalContext.current.getSharedPreferences("section_sort_preferences", android.content.Context.MODE_PRIVATE)
    var descending by remember { mutableStateOf(sortPreferences.getBoolean("direction:songs", false)) }
    val displayedSongs = remember(state.songs, descending) { if (descending) state.songs.reversed() else state.songs }

    val snackbarHostState = remember { SnackbarHostState() }
    var trackForPlaylistDialog by remember { mutableStateOf<MediaItemModel?>(null) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedTrackIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showBulkPlaylistDialog by remember { mutableStateOf(false) }
    BackHandler(enabled = isSelectionMode || state.searchQuery.isNotBlank()) {
        if (isSelectionMode) { isSelectionMode = false; selectedTrackIds = emptySet() } else viewModel.onSearchQueryChange("")
    }
    LaunchedEffect(state.songs) { selectedTrackIds = selectedTrackIds.intersect(state.songs.map { it.id }.toSet()) }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusMessage()
    }

    PullToRefreshBox(isRefreshing = state.isScanning, onRefresh = viewModel::quickScanLibrary, modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            LibraryHeader(
                trackCount = state.songs.size,
                isScanning = state.isScanning,
                onRefresh = { viewModel.fullScanLibrary() },
            )

            if (state.isScanning) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::onSearchQueryChange,
                placeholder = { Text("Search songs, artists, albums...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.onSearchQueryChange("") }) {
                            Icon(Icons.Rounded.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )

            SortChipBar(
                sectionKey = "songs",
                options = SortOrder.entries.map { it.name to it.label },
                selectedKey = state.sortOrder.name,
                descending = descending,
                onSelect = { key -> SortOrder.entries.firstOrNull { it.name == key }?.let(viewModel::onSortOrderChange) },
                onToggleDirection = {
                    descending = !descending
                    sortPreferences.edit().putBoolean("direction:songs", descending).apply()
                },
            )

            if (!isSelectionMode) {
                TextButton(onClick = { isSelectionMode = true; selectedTrackIds = emptySet() }, modifier = Modifier.padding(horizontal = 16.dp)) { Text("Select") }
            }
            if (isSelectionMode) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { isSelectionMode = false; selectedTrackIds = emptySet() }) { Text("Close") }
                    Text("${selectedTrackIds.size} selected", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { selectedTrackIds = if (selectedTrackIds.size == state.songs.size) emptySet() else state.songs.map { it.id }.toSet() }) { Text(if (selectedTrackIds.size == state.songs.size) "Clear all" else "Select all") }
                    TextButton(enabled = selectedTrackIds.isNotEmpty(), onClick = { showBulkPlaylistDialog = true }) { Text("Add to playlist") }
                }
            }
            LibraryTracksList(
                tracks = displayedSongs,
                currentTrackId = currentPlaying?.id,
                isPlaying = isPlaying,
                onPlay = { track -> viewModel.playSong(track, displayedSongs) },
                onPlayNext = viewModel::playNext,
                onAddToQueue = viewModel::addToQueue,
                onAddToPlaylist = { track -> trackForPlaylistDialog = track },
                onScanRequested = viewModel::fullScanLibrary,
                scrollToTopEvents = viewModel.scrollToTopRequests,
                selectionMode = isSelectionMode,
                selectedIds = selectedTrackIds,
                onToggleSelection = { id -> selectedTrackIds = if (id in selectedTrackIds) selectedTrackIds - id else selectedTrackIds + id },
                onLongPressSelection = { id -> isSelectionMode = true; selectedTrackIds = selectedTrackIds + id },
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp),
        )
        }
    }

    if (showBulkPlaylistDialog) {
        AddToPlaylistDialog(trackTitle = "${selectedTrackIds.size} selected songs", playlists = state.playlists, onSelectPlaylist = { playlist ->
            viewModel.addTracksToPlaylist(playlist.playlistId, playlist.name, selectedTrackIds.toList())
            selectedTrackIds = emptySet(); isSelectionMode = false; showBulkPlaylistDialog = false
        }, onDismiss = { showBulkPlaylistDialog = false })
    }

    trackForPlaylistDialog?.let { selectedTrack ->
        AddToPlaylistDialog(
            trackTitle = selectedTrack.title,
            playlists = state.playlists,
            onSelectPlaylist = { playlist ->
                viewModel.addToPlaylist(playlist.playlistId, playlist.name, selectedTrack.id)
                trackForPlaylistDialog = null
            },
            onDismiss = { trackForPlaylistDialog = null },
        )
    }
}

@Composable
private fun LibraryHeader(
    trackCount: Int,
    isScanning: Boolean,
    onRefresh: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Songs",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Text(
                    text = "$trackCount",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        IconButton(onClick = onRefresh, enabled = !isScanning) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = "Full storage scan",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
fun LibraryTracksList(
    tracks: List<MediaItemModel>,
    currentTrackId: Long?,
    isPlaying: Boolean,
    onPlay: (MediaItemModel) -> Unit,
    onPlayNext: (MediaItemModel) -> Unit,
    onAddToQueue: (MediaItemModel) -> Unit,
    onAddToPlaylist: (MediaItemModel) -> Unit,
    onScanRequested: () -> Unit,
    scrollToTopEvents: SharedFlow<Unit>? = null,
    customReorder: Boolean = false,
    onMoveCustomItem: (Long, Int) -> Unit = { _, _ -> },
    selectionMode: Boolean = false,
    selectedIds: Set<Long> = emptySet(),
    onToggleSelection: (Long) -> Unit = {},
    onLongPressSelection: (Long) -> Unit = {},
) {
    if (tracks.isEmpty()) {
        EmptyLibraryPlaceholder(onScanRequested = onScanRequested)
        return
    }

    val listState = rememberLazyListState()
    LaunchedEffect(scrollToTopEvents) { scrollToTopEvents?.collect { listState.animateScrollToItem(0) } }
    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(
                items = tracks,
                key = { it.id },
                contentType = { "track" },
            ) { track ->
                SongRow(
                    track = track,
                    isCurrent = track.id == currentTrackId,
                    isPlaying = isPlaying && track.id == currentTrackId,
                    onClick = { onPlay(track) },
                    onPlayNext = { onPlayNext(track) },
                    onAddToQueue = { onAddToQueue(track) },
                    onAddToPlaylist = { onAddToPlaylist(track) },
                    selectionMode = selectionMode,
                    isSelected = track.id in selectedIds,
                    onToggleSelection = { onToggleSelection(track.id) },
                    onLongPressSelection = { onLongPressSelection(track.id) },
                    customReorder = customReorder,
                    onMoveUp = { onMoveCustomItem(track.id, -1) },
                    onMoveDown = { onMoveCustomItem(track.id, 1) },
                )
            }
        }
        FastScroller(
            listState = listState,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 2.dp, top = 8.dp, bottom = 8.dp),
        )
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun SongRow(
    track: MediaItemModel,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onToggleSelection: () -> Unit = {},
    onLongPressSelection: () -> Unit = {},
    customReorder: Boolean = false,
    onMoveUp: () -> Unit = {},
    onMoveDown: () -> Unit = {},
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isCurrent) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
                } else {
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                },
            )
            .combinedClickable(
                onClick = if (selectionMode) onToggleSelection else onClick,
                onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onLongPressSelection() },
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (selectionMode) Checkbox(checked = isSelected, onCheckedChange = { onToggleSelection() })
        LocalMediaArtwork(
            filePath = track.filePath,
            mediaType = track.mediaType,
            size = 48.dp,
            cornerRadius = 10.dp,
        )

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                    color = if (isCurrent) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (track.mediaType == MediaType.VIDEO) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = track.videoWidthPx?.takeIf { it > 0 }?.let { width ->
                                track.videoHeightPx?.takeIf { it > 0 }?.let { height ->
                                    "VIDEO • ${minOf(width, height)}p"
                                }
                            } ?: "VIDEO",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${track.artist} • ${track.album}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (isCurrent) {
            EqualizerIndicator(isPlaying = isPlaying)
        } else {
            Text(
                text = formatDurationMs(track.durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (!selectionMode && customReorder) {
            Column {
                TextButton(onClick = onMoveUp) { Text("↑") }
                TextButton(onClick = onMoveDown) { Text("↓") }
            }
        }
        if (!selectionMode && !customReorder) Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Track options",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
            ) {
                DropdownMenuItem(
                    text = { Text("Play") },
                    leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) },
                    onClick = {
                        menuExpanded = false
                        onClick()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Play Next") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) },
                    onClick = {
                        menuExpanded = false
                        onPlayNext()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Add to Queue") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) },
                    onClick = {
                        menuExpanded = false
                        onAddToQueue()
                    },
                )
                DropdownMenuItem(
                    text = { Text("Add to Playlist") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                    onClick = {
                        menuExpanded = false
                        onAddToPlaylist()
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryFoldersList(
    folders: List<FolderSummary>,
    onFolderClick: (String) -> Unit,
    onScanRequested: () -> Unit,
    selectionMode: Boolean = false,
    selectedPaths: Set<String> = emptySet(),
    onToggleSelection: (String) -> Unit = {},
    onLongPressSelection: (String) -> Unit = {},
) {
    val haptic = LocalHapticFeedback.current
    if (folders.isEmpty()) {
        EmptyLibraryPlaceholder(onScanRequested = onScanRequested)
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(
            items = folders,
            key = { it.path },
            contentType = { "folder" },
        ) { folder ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = if (folder.path in selectedPaths) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp).combinedClickable(
                        onClick = { if (selectionMode) onToggleSelection(folder.path) else onFolderClick(folder.path) },
                        onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onLongPressSelection(folder.path) },
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = folder.displayName,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${folder.trackCount} items • ${folder.path}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyLibraryPlaceholder(onScanRequested: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
            modifier = Modifier.size(64.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "No songs found yet",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Run a full scan to discover media in every accessible folder on your device.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onScanRequested, shape = RoundedCornerShape(14.dp)) {
            Text("Full Scan")
        }
    }
}

@Composable
fun AddToPlaylistDialog(
    trackTitle: String,
    playlists: List<PlaylistModel>,
    onSelectPlaylist: (PlaylistModel) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to Playlist") },
        text = {
            if (playlists.isEmpty()) {
                Text("No playlists created yet. Create one in the Playlists tab first.")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = trackTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    playlists.forEach { playlist ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectPlaylist(playlist) },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(playlist.displayName, fontWeight = FontWeight.Medium)
                                Text(
                                    "${playlist.trackCount} tracks",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
