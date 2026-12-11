package com.example.musicplayer.ui.videos

// Context: Local video list, search, selection and playback actions.

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.player.PlayerController
import com.example.musicplayer.ui.songs.AddToPlaylistDialog
import com.example.musicplayer.ui.songs.LibraryTracksList
import com.example.musicplayer.ui.components.SortChipBar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideosScreen(
    viewModel: VideosViewModel,
    playerController: PlayerController,
    modifier: Modifier = Modifier,
    onVideo: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val currentPlaying by playerController.currentMediaItem.collectAsStateWithLifecycle()
    val isPlaying by playerController.isPlaying.collectAsStateWithLifecycle()
    val sortPreferences = LocalContext.current.getSharedPreferences("section_sort_preferences", android.content.Context.MODE_PRIVATE)
    LaunchedEffect(Unit) {
        val savedDirection = sortPreferences.getBoolean("direction:videos", true)
        if ((viewModel.uiState.value.sortDirection == VideoSortDirection.DESCENDING) != savedDirection) viewModel.toggleSortDirection()
        sortPreferences.getString("selected:videos", null)?.let { key -> VideoSortOrder.entries.firstOrNull { it.name == key }?.let(viewModel::onSortOrderChange) }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    var videoForPlaylistDialog by remember { mutableStateOf<MediaItemModel?>(null) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedVideoIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showBulkPlaylistDialog by remember { mutableStateOf(false) }
    BackHandler(enabled = isSelectionMode || state.searchQuery.isNotBlank()) {
        if (isSelectionMode) { isSelectionMode = false; selectedVideoIds = emptySet() } else viewModel.onSearchQueryChange("")
    }
    LaunchedEffect(state.videos) { selectedVideoIds = selectedVideoIds.intersect(state.videos.map { it.id }.toSet()) }

    LaunchedEffect(state.statusMessage) {
        val message = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearStatusMessage()
    }

    PullToRefreshBox(isRefreshing = state.isScanning, onRefresh = viewModel::quickScanLibrary, modifier = modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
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
                        text = "Videos",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = state.videos.size.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }

                IconButton(
                    onClick = viewModel::fullScanLibrary,
                    enabled = !state.isScanning,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Full video library scan",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (state.isScanning) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::onSearchQueryChange,
                placeholder = { Text("Search videos by title...") },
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
                sectionKey = "videos",
                options = VideoSortOrder.entries.map { it.name to it.label },
                selectedKey = state.sortOrder.name,
                descending = state.sortDirection == VideoSortDirection.DESCENDING,
                directionEnabled = state.sortOrder != VideoSortOrder.CUSTOM,
                onSelect = { key ->
                    sortPreferences.edit().putString("selected:videos", key).apply()
                    VideoSortOrder.entries.firstOrNull { it.name == key }?.let(viewModel::onSortOrderChange)
                },
                onToggleDirection = {
                    if (state.sortOrder != VideoSortOrder.CUSTOM) viewModel.toggleSortDirection()
                    sortPreferences.edit().putBoolean("direction:videos", state.sortDirection != VideoSortDirection.DESCENDING).apply()
                },
            )

            if (!isSelectionMode) {
                TextButton(onClick = { isSelectionMode = true; selectedVideoIds = emptySet() }, modifier = Modifier.padding(horizontal = 16.dp)) { Text("Select") }
            }
            if (isSelectionMode) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { isSelectionMode = false; selectedVideoIds = emptySet() }) { Text("Close") }
                    Text("${selectedVideoIds.size} selected", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { selectedVideoIds = if (selectedVideoIds.size == state.videos.size) emptySet() else state.videos.map { it.id }.toSet() }) { Text(if (selectedVideoIds.size == state.videos.size) "Clear all" else "Select all") }
                    TextButton(enabled = selectedVideoIds.isNotEmpty(), onClick = { showBulkPlaylistDialog = true }) { Text("Add to playlist") }
                }
            }
            if (state.videos.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("No videos found", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Run a full scan to discover videos in every accessible folder.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(
                        onClick = viewModel::fullScanLibrary,
                        enabled = !state.isScanning,
                    ) {
                        Text("Full Scan")
                    }
                }
            } else {
                LibraryTracksList(
                    tracks = state.videos,
                    currentTrackId = currentPlaying?.id,
                    isPlaying = isPlaying,
                    onPlay = { video ->
                        viewModel.playVideo(video, state.videos)
                        onVideo()
                    },
                    onPlayNext = viewModel::playNext,
                    onAddToQueue = viewModel::addToQueue,
                    onAddToPlaylist = { video -> videoForPlaylistDialog = video },
                    onScanRequested = viewModel::fullScanLibrary,
                    scrollToTopEvents = viewModel.scrollToTopRequests,
                    customReorder = state.sortOrder == VideoSortOrder.CUSTOM,
                    onMoveCustomItem = viewModel::moveVideo,
                    selectionMode = isSelectionMode,
                    selectedIds = selectedVideoIds,
                    onToggleSelection = { id -> selectedVideoIds = if (id in selectedVideoIds) selectedVideoIds - id else selectedVideoIds + id },
                    onLongPressSelection = { id -> isSelectionMode = true; selectedVideoIds = selectedVideoIds + id },
                )
            }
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
        AddToPlaylistDialog(trackTitle = "${selectedVideoIds.size} selected videos", playlists = state.playlists, onSelectPlaylist = { playlist ->
            viewModel.addTracksToPlaylist(playlist.playlistId, playlist.name, selectedVideoIds.toList())
            selectedVideoIds = emptySet(); isSelectionMode = false; showBulkPlaylistDialog = false
        }, onDismiss = { showBulkPlaylistDialog = false })
    }

    videoForPlaylistDialog?.let { video ->
        AddToPlaylistDialog(
            trackTitle = video.title,
            playlists = state.playlists,
            onSelectPlaylist = { playlist ->
                viewModel.addToPlaylist(playlist.playlistId, playlist.name, video.id)
                videoForPlaylistDialog = null
            },
            onDismiss = { videoForPlaylistDialog = null },
        )
    }
}
