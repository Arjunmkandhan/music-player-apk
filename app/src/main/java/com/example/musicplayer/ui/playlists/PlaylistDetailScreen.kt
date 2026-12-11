package com.example.musicplayer.ui.playlists

// Context: Ordinary playlist detail, order and track actions.

import com.example.musicplayer.ui.components.SortChipBar
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.ui.components.LocalMediaArtwork
import com.example.musicplayer.ui.components.FastScroller
import com.example.musicplayer.ui.components.formatDurationMs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Playlist track listing with lightweight drag-and-drop reordering on the handle icon.
 * Dragged changes commit atomically to Room via [PlaylistViewModel.reorderTracks] and sync live
 * with the active Media3 queue.
 */
enum class PlaylistSortOrder(val label: String) { CUSTOM("Custom"), TITLE("Title"), ARTIST("Artist"), DURATION("Duration"), RECENT("Recent"), SIZE("Size") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailScreen(
    playlistId: Long,
    viewModel: PlaylistViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onVideo: () -> Unit = {},
) {
    val dbTracks by remember(playlistId) { viewModel.observeTracks(playlistId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val summary by remember(playlistId) { viewModel.observePlaylistSummary(playlistId) }
        .collectAsStateWithLifecycle(initialValue = null)
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()

    var localTracks by remember { mutableStateOf(dbTracks) }
    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var initialDragIndex by remember { mutableIntStateOf(-1) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedTrackIds by remember(playlistId) { mutableStateOf<Set<Long>>(emptySet()) }
    var showBulkRemoveConfirmation by remember { mutableStateOf(false) }
    var sortOrder by rememberSaveable(playlistId) { mutableStateOf(PlaylistSortOrder.CUSTOM) }
    var draft by rememberSaveable(playlistId) { mutableStateOf<List<Long>?>(null) }
    var saving by remember { mutableStateOf(false) }
    var reorderError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val playlistListState = rememberLazyListState()
    val sortPreferences = LocalContext.current.getSharedPreferences("section_sort_preferences", android.content.Context.MODE_PRIVATE)
    var descending by rememberSaveable(playlistId) { mutableStateOf(sortPreferences.getBoolean("direction:playlist-detail-$playlistId", false)) }
    val displayedTracks = remember(localTracks, sortOrder, descending) {
        val sorted = sortPlaylistTracks(localTracks, sortOrder)
        if (descending && sortOrder != PlaylistSortOrder.CUSTOM) sorted.reversed() else sorted
    }
    BackHandler(enabled = isSelectionMode && draft == null && !showBulkRemoveConfirmation) {
        isSelectionMode = false
        selectedTrackIds = emptySet()
    }

    fun playFrom(index: Int, shuffle: Boolean = false) {
        val track = displayedTracks.getOrNull(index) ?: return
        viewModel.playPlaylist(playlistId, displayedTracks, index, shuffle)
        if (track.mediaType == MediaType.VIDEO) onVideo()
    }

    LaunchedEffect(dbTracks) {
        selectedTrackIds = selectedTrackIds.intersect(dbTracks.map { it.id }.toSet())
        if (selectedTrackIds.isEmpty()) isSelectionMode = false
    }

    LaunchedEffect(dbTracks) {
        if (draggingIndex == -1) {
            localTracks = dbTracks
        }
    }

    val draftIds = draft
    if (draftIds != null) {
        val tracksById = remember(dbTracks) { dbTracks.associateBy { it.id } }
        val valid = draftIds.size == tracksById.size && draftIds.toSet() == tracksById.keys
        BackHandler { if (!saving) draft = null }
        Scaffold(
            modifier = modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = { Text("Reorder tracks", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        IconButton(enabled = !saving, onClick = { draft = null }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Cancel reorder")
                        }
                    },
                    actions = {
                        TextButton(enabled = valid && !saving, onClick = {
                            saving = true
                            reorderError = null
                            scope.launch {
                                try {
                                    if (viewModel.saveTrackOrder(playlistId, draftIds)) {
                                        sortOrder = PlaylistSortOrder.CUSTOM
                                        sortPreferences.edit().putString("selected:playlist-detail-$playlistId", PlaylistSortOrder.CUSTOM.name).apply()
                                        draft = null
                                    } else {
                                        reorderError = "Playlist changed. Cancel and reopen reorder."
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    reorderError = "Could not save the custom order."
                                } finally {
                                    saving = false
                                }
                            }
                        }) { Text("Save") }
                    },
                )
            },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                when {
                    !valid -> Text("Playlist changed. Cancel and reopen reorder.", Modifier.padding(16.dp))
                    else -> {
                        reorderError?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
                        PlaylistReorderList(
                            tracks = draftIds.mapNotNull { id -> tracksById[id]?.let { PlaylistReorderTrack(id, it.title) } },
                            enabled = !saving,
                            onMove = { from, to -> draft = draftIds.moveTrack(from, to) },
                        )
                    }
                }
            }
        }
        return
    }

    val rowStepPx = with(LocalDensity.current) { 68.dp.toPx() }

    PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = { viewModel.refreshPlaylist(playlistId) }, modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = summary?.name ?: "Playlist",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (isSelectionMode) "${selectedTrackIds.size} of ${localTracks.size} selected"
                    else "${localTracks.size} tracks",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (localTracks.isNotEmpty()) {
                TextButton(onClick = {
                    isSelectionMode = !isSelectionMode
                    selectedTrackIds = emptySet()
                }) { Text(if (isSelectionMode) "Cancel" else "Select") }
            }
        }

        if (isSelectionMode && localTracks.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = {
                    selectedTrackIds = if (selectedTrackIds.size == localTracks.size) emptySet()
                    else localTracks.map { it.id }.toSet()
                }) {
                    Text(if (selectedTrackIds.size == localTracks.size) "Deselect all" else "Select all")
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(enabled = selectedTrackIds.isNotEmpty(), onClick = { showBulkRemoveConfirmation = true }) {
                    Text("Remove (${selectedTrackIds.size})")
                }
            }
        }

        if (localTracks.isNotEmpty() && !isSelectionMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = { playFrom(0) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Play All")
                }
                OutlinedButton(
                    onClick = { playFrom(0, shuffle = true) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.Shuffle, contentDescription = null)
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Shuffle")
                }
            }
        }

        if (localTracks.isNotEmpty() && !isSelectionMode) {
            SortChipBar(
                sectionKey = "playlist-detail-$playlistId",
                options = PlaylistSortOrder.entries.map { it.name to it.label },
                selectedKey = sortOrder.name,
                descending = descending,
                directionEnabled = sortOrder != PlaylistSortOrder.CUSTOM,
                onSelect = { key -> PlaylistSortOrder.entries.firstOrNull { it.name == key }?.let { sortOrder = it } },
                onActivate = { key ->
                    if (key == PlaylistSortOrder.CUSTOM.name && dbTracks.size > 1) {
                        reorderError = null
                        draft = dbTracks.map { it.id }
                        true
                    } else false
                },
                onToggleDirection = {
                    descending = !descending
                    sortPreferences.edit().putBoolean("direction:playlist-detail-$playlistId", descending).apply()
                },
            )
        }

        if (localTracks.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No tracks yet. Add songs from the Library tab.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = playlistListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(
                    items = displayedTracks,
                    key = { _, item -> item.id },
                ) { index, track ->
                    val isDragging = index == draggingIndex
                    PlaylistTrackRow(
                        track = track,
                        isDragging = isDragging,
                        translationY = if (isDragging) dragOffsetY else 0f,
                        isSelected = track.id in selectedTrackIds,
                        selectionMode = isSelectionMode,
                        onToggleSelection = {
                            selectedTrackIds = if (track.id in selectedTrackIds) selectedTrackIds - track.id
                            else selectedTrackIds + track.id
                        },
                        onLongPressSelection = { isSelectionMode = true; selectedTrackIds = selectedTrackIds + track.id },
                        onPlay = { playFrom(index) },
                        onRemove = { viewModel.removeTrackFromPlaylist(playlistId, track.id) },
                        dragModifier = if (sortOrder == PlaylistSortOrder.CUSTOM && !isSelectionMode) {
                            Modifier.pointerInput(track.id) {
                            detectVerticalDragGestures(
                                onDragStart = {
                                    draggingIndex = localTracks.indexOfFirst { it.id == track.id }
                                    initialDragIndex = draggingIndex
                                    dragOffsetY = 0f
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    val current = draggingIndex
                                    if (current !in localTracks.indices) return@detectVerticalDragGestures
                                    dragOffsetY += dragAmount
                                    if (dragOffsetY > rowStepPx * 0.65f && current < localTracks.lastIndex) {
                                        val mutable = localTracks.toMutableList()
                                        mutable.add(current + 1, mutable.removeAt(current))
                                        localTracks = mutable
                                        draggingIndex = current + 1
                                        dragOffsetY -= rowStepPx
                                    } else if (dragOffsetY < -rowStepPx * 0.65f && current > 0) {
                                        val mutable = localTracks.toMutableList()
                                        mutable.add(current - 1, mutable.removeAt(current))
                                        localTracks = mutable
                                        draggingIndex = current - 1
                                        dragOffsetY += rowStepPx
                                    }
                                },
                                onDragEnd = {
                                    val finalIdx = draggingIndex
                                    val startIdx = initialDragIndex
                                    draggingIndex = -1
                                    initialDragIndex = -1
                                    dragOffsetY = 0f
                                    if (startIdx >= 0 && finalIdx >= 0 && startIdx != finalIdx) {
                                        viewModel.reorderTracks(
                                            playlistId = playlistId,
                                            orderedMediaIds = localTracks.map { it.id },
                                        )
                                    }
                                },
                                onDragCancel = {
                                    draggingIndex = -1
                                    initialDragIndex = -1
                                    dragOffsetY = 0f
                                    localTracks = dbTracks
                                },
                            )
                            }
                        } else null,
                    )
                }
            }
            FastScroller(listState = playlistListState, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 2.dp, top = 8.dp, bottom = 8.dp))
            }
        }
        }
    }

    if (showBulkRemoveConfirmation) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showBulkRemoveConfirmation = false },
            title = { Text("Remove selected tracks?") },
            text = { Text("The selected tracks will be removed from this playlist. Their files will remain on your device.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.removeTracksFromPlaylist(playlistId, selectedTrackIds)
                    selectedTrackIds = emptySet()
                    isSelectionMode = false
                    showBulkRemoveConfirmation = false
                }) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { showBulkRemoveConfirmation = false }) { Text("Cancel") }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaylistTrackRow(
    track: MediaItemModel,
    isDragging: Boolean,
    translationY: Float,
    isSelected: Boolean,
    selectionMode: Boolean,
    onToggleSelection: () -> Unit,
    onLongPressSelection: () -> Unit,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
    dragModifier: Modifier?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isDragging) 1f else 0f)
            .graphicsLayer {
                this.translationY = translationY
                scaleX = if (isDragging) 1.02f else 1f
                scaleY = if (isDragging) 1.02f else 1f
            }
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isDragging) {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                } else {
                    MaterialTheme.colorScheme.surface
                },
            )
            .combinedClickable(onClick = if (selectionMode) onToggleSelection else onPlay, onLongClickLabel = "Select track", onLongClick = onLongPressSelection)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (selectionMode) {
            Checkbox(checked = isSelected, onCheckedChange = { onToggleSelection() })
        }

        LocalMediaArtwork(
            filePath = track.filePath,
            mediaType = track.mediaType,
            size = 44.dp,
            cornerRadius = 8.dp,
        )

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${track.artist} • ${formatDurationMs(track.durationMs)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (!selectionMode) {
            IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Remove from playlist",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        if (dragModifier != null) Box(
            modifier = dragModifier
                .size(36.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.DragHandle,
                contentDescription = "Drag to reorder",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

internal fun sortPlaylistTracks(
    tracks: List<MediaItemModel>,
    order: PlaylistSortOrder,
): List<MediaItemModel> = when (order) {
    PlaylistSortOrder.CUSTOM -> tracks
    PlaylistSortOrder.TITLE -> tracks.sortedBy { it.title.lowercase() }
    PlaylistSortOrder.ARTIST -> tracks.sortedBy { it.artist.lowercase() }
    PlaylistSortOrder.DURATION -> tracks.sortedByDescending { it.durationMs }
    PlaylistSortOrder.RECENT -> tracks.sortedByDescending { it.dateAddedSec }
    PlaylistSortOrder.SIZE -> tracks.sortedByDescending { it.sizeBytes }
}
