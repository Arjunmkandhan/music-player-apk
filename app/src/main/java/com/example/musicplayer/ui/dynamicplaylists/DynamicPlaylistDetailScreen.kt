package com.example.musicplayer.ui.dynamicplaylists

// Context: Track-first remote playlist detail, sorting and explicit custom reorder.

import androidx.compose.material3.Checkbox
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import com.example.musicplayer.ui.components.collectWhileStarted
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.musicplayer.data.local.entity.BatchJobItemEntity
import com.example.musicplayer.data.local.entity.BatchJobItemStatus
import com.example.musicplayer.data.local.entity.BatchJobStatus
import com.example.musicplayer.download.BatchTransferProgress
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryEntity
import com.example.musicplayer.data.local.entity.MediaItemModel
import com.example.musicplayer.ui.components.LocalMediaArtwork
import com.example.musicplayer.ui.components.formatDurationMs
import com.example.musicplayer.ui.playlists.PlaylistReorderList
import com.example.musicplayer.ui.playlists.PlaylistReorderTrack
import com.example.musicplayer.ui.playlists.moveTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

private enum class PlaylistPanel { DOWNLOADS, SETTINGS, ARCHIVE, PURGE }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DynamicPlaylistDetailScreen(
    playlistId: Long,
    viewModel: DynamicPlaylistViewModel,
    onBack: () -> Unit,
    onPlayTracks: (List<MediaItemModel>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val detailFlow: Flow<PlaylistJobDetailState?> = remember(viewModel, playlistId) { viewModel.observeJobDetail(playlistId) }
    val detail by detailFlow.collectWhileStarted(null)
    val mediaById by remember(viewModel, playlistId) { viewModel.observeMediaById(playlistId) }.collectWhileStarted(emptyMap())
    val syncing by viewModel.syncingPlaylistIds.collectWhileStarted(emptySet())
    val isSyncing = playlistId in syncing
    val message by viewModel.message.collectWhileStarted(null)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    val playlist = detail?.playlist
    val entries = detail?.entries.orEmpty()
    val batches = detail?.jobs.orEmpty()
    val latestItems = detail?.itemsNewestFirst.orEmpty()
    val itemsByEntry = remember(latestItems) { latestItems.distinctBy { it.entryId }.associateBy { it.entryId } }
    val activeJob = batches.firstOrNull { it.status in activeDownloadStatuses }
    val currentJob = activeJob ?: batches.firstOrNull()
    val transfers = observeTrackTransfers(viewModel, activeJob)
    val canQueue = activeJob == null && !isSyncing

    var metadataSort by rememberSaveable(playlistId) { mutableStateOf<DynamicPlaylistSort?>(null) }
    var descending by rememberSaveable(playlistId) { mutableStateOf(false) }
    val sort = metadataSort ?: if (playlist?.orderedEnabled == false) DynamicPlaylistSort.CUSTOM else DynamicPlaylistSort.SOURCE
    val displayedEntries = remember(entries, sort, mediaById, descending) {
        sortDynamicPlaylistEntries(entries, sort, mediaById, descending)
    }
    val entriesById = remember(entries) { entries.associateBy { it.entryId } }
    var draft by rememberSaveable(playlistId) { mutableStateOf<List<Long>?>(null) }
    var saving by remember { mutableStateOf(false) }
    val draftIds = draft
    val draftMatchesPlaylist = draftIds?.let { it.size == entries.size && it.toSet() == entriesById.keys } == true
    var panel by rememberSaveable(playlistId) { mutableStateOf<PlaylistPanel?>(null) }
    var trackId by rememberSaveable(playlistId) { mutableStateOf<Long?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    var selectedEntries by rememberSaveable(playlistId) { mutableStateOf<List<Long>>(emptyList()) }
    LaunchedEffect(entries) { selectedEntries = selectedEntries.filter { it in entriesById } }
    BackHandler(enabled = selectedEntries.isNotEmpty() && draftIds == null && panel == null && trackId == null) { selectedEntries = emptyList() }
    LaunchedEffect(sort, descending) { listState.scrollToItem(0) }
    BackHandler(enabled = draftIds != null && panel == null && trackId == null) { if (!saving) draft = null }

    fun startReorder() {
        draft = sortDynamicPlaylistEntries(entries, DynamicPlaylistSort.CUSTOM).map { it.entryId }
    }

    fun playFrom(entryId: Long?) {
        scope.launch {
            val queue = viewModel.loadPlaybackQueue(playlistId, displayedEntries, entryId)
            if (queue.tracks.isNotEmpty()) {
                onPlayTracks(queue.tracks, queue.startIndex)
            } else if (entryId != null) {
                trackId = entryId
            } else {
                snackbar.showSnackbar("No downloaded tracks are available.")
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (draftIds != null) "Reorder tracks" else playlist?.displayName ?: "Remote playlist",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { if (draftIds != null) draft = null else if (selectedEntries.isNotEmpty()) selectedEntries = emptyList() else onBack() },
                            enabled = !saving,
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, if (draftIds == null) "Back" else "Cancel reorder")
                        }
                        if (playlist != null && draftIds == null) {
                            val hasFailedTracks = entries.any { itemsByEntry[it.entryId]?.status == BatchJobItemStatus.FAILED }
                            val failedJob = currentJob?.takeIf { it.status == BatchJobStatus.FAILED && it.lastError != null }
                            Box {
                                IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreVert, "Playlist options") }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(text = { Text("Sync now") }, enabled = canQueue && playlist.dynamicSyncEnabled,
                                        onClick = { menuOpen = false; viewModel.syncPlaylist(playlistId) })
                                    DropdownMenuItem(text = { Text("Play downloaded tracks") }, enabled = mediaById.isNotEmpty(),
                                        onClick = { menuOpen = false; playFrom(null) })
                                    DropdownMenuItem(text = { Text("Download missing tracks") }, enabled = canQueue && entries.isNotEmpty(),
                                        onClick = { menuOpen = false; viewModel.downloadMissingTracks(playlistId) })
                                    DropdownMenuItem(text = { Text("Retry downloads") }, enabled = canQueue && (hasFailedTracks || failedJob != null),
                                        onClick = {
                                            menuOpen = false
                                            if (failedJob != null) viewModel.restartJob(failedJob.jobId)
                                            else viewModel.downloadMissingTracks(playlistId, failedOnly = true)
                                        })
                                    DropdownMenuItem(text = { Text("Download status") }, onClick = { menuOpen = false; panel = PlaylistPanel.DOWNLOADS })
                                    DropdownMenuItem(text = { Text("Reorder tracks") }, enabled = entries.size > 1 && !isSyncing,
                                        onClick = {
                                            menuOpen = false
                                            startReorder()
                                        })
                                    HorizontalDivider()
                                    DropdownMenuItem(text = { Text("Playlist settings") }, onClick = { menuOpen = false; panel = PlaylistPanel.SETTINGS })
                                    DropdownMenuItem(text = { Text("Archive & storage") }, onClick = { menuOpen = false; panel = PlaylistPanel.ARCHIVE })
                                }
                            }
                        }
                    }
                },
                actions = {
                    if (draftIds != null) {
                        TextButton(enabled = draftMatchesPlaylist && !isSyncing && !saving, onClick = {
                            saving = true
                            scope.launch {
                                try {
                                    if (viewModel.saveCustomOrder(playlistId, draftIds)) {
                                        metadataSort = null
                                        draft = null
                                    } else {
                                        snackbar.showSnackbar("Playlist changed. Cancel and reopen reorder.")
                                    }
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (_: Exception) {
                                    snackbar.showSnackbar("Could not save the custom order.")
                                } finally {
                                    saving = false
                                }
                            }
                        }) { Text("Save") }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when {
                detail == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                playlist == null -> Text("Playlist not found.", Modifier.padding(24.dp))
                draftIds != null -> {
                    if (!draftMatchesPlaylist) {
                        Text("Playlist changed. Cancel and reopen reorder.", Modifier.padding(16.dp))
                    } else {
                        PlaylistReorderList(
                            tracks = draftIds.mapNotNull { id ->
                                entriesById[id]?.let { PlaylistReorderTrack(id, it.title) }
                            },
                            enabled = !saving && !isSyncing,
                            onMove = { from, to -> draft = draftIds.moveTrack(from, to) },
                        )
                    }
                }
                entries.isEmpty() -> Text("No playlist tracks have been imported yet.", Modifier.padding(24.dp))
                else -> {
                    RemoteSortChips(
                        selected = sort,
                        descending = descending,
                        reorderEnabled = entries.size > 1 && !isSyncing,
                        onReorder = ::startReorder,
                        onSort = { next ->
                            descending = next.defaultDescending
                            metadataSort = next.takeIf { it.usesDirection }
                            if (!next.usesDirection) viewModel.setSourceOrder(playlistId, next == DynamicPlaylistSort.SOURCE)
                        },
                        onToggleDirection = { descending = !descending },
                    )
                    if (selectedEntries.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${selectedEntries.size} selected", Modifier.weight(1f))
                            TextButton(onClick = { selectedEntries = if (selectedEntries.size == entries.size) emptyList() else entries.map { it.entryId } }) { Text("Select all") }
                            TextButton(onClick = {
                                scope.launch {
                                    val queue = viewModel.loadPlaybackQueue(playlistId, displayedEntries.filter { it.entryId in selectedEntries })
                                    if (queue.tracks.isNotEmpty()) onPlayTracks(queue.tracks, queue.startIndex)
                                    else snackbar.showSnackbar("No downloaded tracks selected.")
                                }
                            }) { Text("Play selected") }
                            TextButton(onClick = { selectedEntries = emptyList() }) { Text("Close") }
                        }
                    }
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        items(displayedEntries, key = { it.entryId }) { entry ->
                            val media = mediaById[entry.mediaId]
                            val item = itemsByEntry[entry.entryId]
                            RemoteTrackRow(entry, media, item, item.transferFrom(transfers), onClick = {
                                if (selectedEntries.isNotEmpty()) {
                                    selectedEntries = if (entry.entryId in selectedEntries) selectedEntries - entry.entryId else selectedEntries + entry.entryId
                                } else if (media == null) trackId = entry.entryId else playFrom(entry.entryId)
                            }, selected = if (selectedEntries.isNotEmpty()) entry.entryId in selectedEntries else null,
                                onLongPress = { if (entry.entryId !in selectedEntries) selectedEntries = selectedEntries + entry.entryId })
                        }
                    }
                }
            }
        }
    }

    if (playlist != null) when (panel) {
        PlaylistPanel.DOWNLOADS -> RemotePlaylistDialog("Download status", onClose = { panel = null }) {
            if (isSyncing) Text("Sync in progress…")
            if (currentJob != null) {
                val items = latestItems.filter { it.jobId == currentJob.jobId }
                JobSummary(currentJob, items, transfers)
                JobActions(currentJob, items, viewModel, isSyncing)
            } else if (!isSyncing) Text("No download jobs yet.")
        }
        PlaylistPanel.SETTINGS -> RemotePlaylistDialog("Playlist settings", onClose = { panel = null }) {
            ListItem(headlineContent = { Text("Enable dynamic sync") }, trailingContent = {
                Switch(checked = playlist.dynamicSyncEnabled, onCheckedChange = { viewModel.setDynamicSync(playlistId, it) },
                    enabled = !isSyncing, modifier = Modifier.padding(start = 8.dp).semantics { contentDescription = "Enable dynamic sync" })
            })
        }
        PlaylistPanel.ARCHIVE, PlaylistPanel.PURGE -> RemoteArchiveDialog(
            playlistId, viewModel, confirmPurge = panel == PlaylistPanel.PURGE,
            onReviewPurge = { panel = PlaylistPanel.PURGE }, onClose = { panel = null },
        )
        null -> Unit
    }

    trackId?.let(entriesById::get)?.let { entry ->
        val item = itemsByEntry[entry.entryId]
        val itemJob = batches.firstOrNull { it.jobId == item?.jobId }
        RemoteTrackDialog(
            entry, item, item.transferFrom(transfers), viewModel,
            canQueue = canQueue,
            canRetry = canQueue && itemJob?.status in retryableJobStatuses,
            canChooseMatch = !isSyncing && (activeJob == null || activeJob.jobId == itemJob?.jobId),
            onClose = { trackId = null },
        )
    }
}

private val retryableJobStatuses = setOf(BatchJobStatus.FAILED, BatchJobStatus.COMPLETED_WITH_ERRORS)

@Composable
private fun RemoteSortChips(
    selected: DynamicPlaylistSort,
    descending: Boolean,
    reorderEnabled: Boolean,
    onReorder: () -> Unit,
    onSort: (DynamicPlaylistSort) -> Unit,
    onToggleDirection: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        LazyRow(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(DynamicPlaylistSort.entries) { sort ->
                val canReorder = sort == DynamicPlaylistSort.CUSTOM && reorderEnabled
                FilterChip(
                    selected = sort == selected,
                    onClick = { if (canReorder) onReorder() else onSort(sort) },
                    label = { Text(sort.label) },
                    trailingIcon = if (canReorder) {
                        { Icon(Icons.Rounded.Edit, contentDescription = "Edit custom order", modifier = Modifier.size(18.dp)) }
                    } else null,
                )
            }
        }
        if (selected.usesDirection) {
            IconButton(onClick = onToggleDirection) {
                Icon(
                    if (descending) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
                    if (descending) "Sort ascending" else "Sort descending",
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RemoteTrackRow(
    entry: DynamicPlaylistEntryEntity,
    media: MediaItemModel?,
    item: BatchJobItemEntity?,
    progress: BatchTransferProgress?,
    onClick: () -> Unit,
    selected: Boolean? = null,
    onLongPress: () -> Unit = {},
) {
    val duration = entry.displayDuration(media)
    val artist = entry.displayArtist(media)
    ListItem(
        modifier = Modifier.combinedClickable(onClickLabel = if (selected != null) "Toggle selection" else if (media == null) "Show track actions" else "Play track", onClick = onClick, onLongClickLabel = "Select track", onLongClick = onLongPress),
        leadingContent = {
            if (media != null) LocalMediaArtwork(media.filePath, media.mediaType, size = 44.dp, cornerRadius = 8.dp)
            else Icon(Icons.Rounded.MusicNote, contentDescription = null)
        },
        headlineContent = { Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                artist?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                if (media == null || item?.status == BatchJobItemStatus.DOWNLOADING) {
                    TrackTransferStatus(item, progress)
                }
            }
        },
        trailingContent = {
            if (selected != null) Checkbox(checked = selected, onCheckedChange = null)
            else if (media == null) Icon(Icons.Rounded.MoreVert, contentDescription = null)
            else if (duration != null) Text(formatDurationMs(duration), style = MaterialTheme.typography.bodySmall)
        },
    )
}

@Composable
private fun RemoteTrackDialog(
    entry: DynamicPlaylistEntryEntity,
    item: BatchJobItemEntity?,
    progress: BatchTransferProgress?,
    viewModel: DynamicPlaylistViewModel,
    canQueue: Boolean,
    canRetry: Boolean,
    canChooseMatch: Boolean,
    onClose: () -> Unit,
) {
    RemotePlaylistDialog(entry.title, onClose) {
        TrackTransferStatus(item, progress)
        item?.lastErrorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        when (item?.status) {
            BatchJobItemStatus.AWAITING_SELECTION -> {
                val candidates = remember(entry.matchSnapshotJson) { viewModel.decodeCandidates(entry)?.candidates.orEmpty() }
                candidates.forEach { candidate ->
                    TextButton(enabled = canChooseMatch, onClick = {
                        onClose()
                        viewModel.selectCandidate(item.jobId, entry.entryId, candidate.candidateId)
                    }) { Text(candidate.video.title) }
                }
            }
            BatchJobItemStatus.FAILED -> Button(enabled = canRetry, onClick = {
                onClose()
                viewModel.retryItem(item.jobId, entry.entryId)
            }) { Text("Retry this track") }
            null, BatchJobItemStatus.CANCELLED, BatchJobItemStatus.SKIPPED, BatchJobItemStatus.SUCCEEDED ->
                Button(enabled = canQueue, onClick = {
                    onClose()
                    viewModel.downloadMissingTracks(entry.playlistId, entry.entryId)
                }) { Text(if (item?.status == BatchJobItemStatus.SUCCEEDED) "Download again" else "Download track") }
            else -> Unit
        }
    }
}

@Composable
private fun RemoteArchiveDialog(
    playlistId: Long,
    viewModel: DynamicPlaylistViewModel,
    confirmPurge: Boolean,
    onReviewPurge: () -> Unit,
    onClose: () -> Unit,
) {
    val archiveStats by viewModel.archiveStats.collectWhileStarted(emptyMap())
    val integrity by viewModel.integrityReports.collectWhileStarted(emptyMap())
    val stats = archiveStats[playlistId]
    LaunchedEffect(playlistId) { viewModel.refreshMaintenance(playlistId) }
    if (confirmPurge && stats != null) {
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text("Permanently purge archived tracks?") },
            text = { Text("Review ${stats.archivedOccurrences} archived tracks (${formatArchiveBytes(stats.totalBytes)}). Shared files and files outside the playlist folder are protected.") },
            confirmButton = { Button(onClick = { onClose(); viewModel.purgeArchived(playlistId) }) { Text("Purge archive") } },
            dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
        )
    } else {
        RemotePlaylistDialog("Archive & storage", onClose) {
            ArchiveAndIntegrityCard(stats, integrity[playlistId], onReviewPurge, onRecreateFolder = {
                viewModel.recreatePlaylistFolder(playlistId)
            })
        }
    }
}

@Composable
private fun RemotePlaylistDialog(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}
