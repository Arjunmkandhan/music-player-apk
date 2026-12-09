package com.example.musicplayer.ui.dynamicplaylists

// Context: Remote playlist list, detail and management interactions.

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.musicplayer.data.local.entity.MediaItemModel
import kotlinx.coroutines.launch
import com.example.musicplayer.data.local.entity.BatchJobEntity
import com.example.musicplayer.data.local.entity.BatchJobItemEntity
import com.example.musicplayer.data.local.entity.BatchJobItemStatus
import com.example.musicplayer.data.local.entity.BatchJobStatus
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryEntity
import com.example.musicplayer.data.source.PlaylistManifest
import com.example.musicplayer.data.source.SourceProvider
import com.example.musicplayer.download.DynamicPlaylistArchiveStats
import com.example.musicplayer.download.DynamicPlaylistFolderAvailability
import com.example.musicplayer.download.DynamicPlaylistIntegrityReport

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DynamicPlaylistsScreen(
    viewModel: DynamicPlaylistViewModel,
    onBack: () -> Unit,
    onPlaylistClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val playlists by viewModel.playlists.collectAsState()
    val jobs by viewModel.jobs.collectAsState()
    val preview by viewModel.preview.collectAsState()
    val message by viewModel.message.collectAsState()
    var showImport by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedPlaylistIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showDeleteConfirmation by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(message) {
        val current = message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(current)
        viewModel.clearMessage()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text("Remote playlists") },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (playlists.isNotEmpty()) {
                        TextButton(onClick = {
                            selectionMode = !selectionMode
                            selectedPlaylistIds = emptySet()
                        }) { Text(if (selectionMode) "Cancel" else "Select") }
                    }
                    IconButton(onClick = { showImport = true }) {
                        Icon(Icons.Rounded.Link, contentDescription = "Import remote playlist")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            Button(onClick = { showImport = true }) { Text("Import playlist") }
        },
    ) { padding ->
        if (playlists.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(28.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))
                Text("No remote playlists yet", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    "Import a public Spotify, YouTube, or YouTube Music playlist. Tracks are previewed before any download is queued.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(18.dp))
                Button(onClick = { showImport = true }) { Text("Import playlist") }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            if (selectionMode) "${selectedPlaylistIds.size} selected" else "Your remote playlists",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (selectionMode) {
                            TextButton(
                                onClick = { selectedPlaylistIds = if (selectedPlaylistIds.size == playlists.size) emptySet() else playlists.map { it.playlistId }.toSet() },
                            ) { Text(if (selectedPlaylistIds.size == playlists.size) "Clear all" else "Select all") }
                        }
                    }
                    if (selectionMode && selectedPlaylistIds.isNotEmpty()) {
                        Button(onClick = { showDeleteConfirmation = true }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.Delete, contentDescription = null)
                            Spacer(Modifier.size(8.dp))
                            Text("Delete ${selectedPlaylistIds.size} selected")
                        }
                    }
                }
                items(playlists, key = { it.playlistId }) { playlist ->
                    val latest = jobs.filter { it.dynamicPlaylistId == playlist.playlistId }.maxByOrNull { it.createdAt }
                    DynamicPlaylistCard(
                        playlist = playlist,
                        latestJob = latest,
                        selectionMode = selectionMode,
                        selected = playlist.playlistId in selectedPlaylistIds,
                        onToggleSelection = {
                            selectedPlaylistIds = if (playlist.playlistId in selectedPlaylistIds) {
                                selectedPlaylistIds - playlist.playlistId
                            } else selectedPlaylistIds + playlist.playlistId
                        },
                        onClick = { onPlaylistClick(playlist.playlistId) },
                    )
                }
            }
        }
    }

    if (showDeleteConfirmation) {
        val selectedNames = playlists.filter { it.playlistId in selectedPlaylistIds }.map { it.displayName }
        AlertDialog(
            onDismissRequest = { showDeleteConfirmation = false },
            title = { Text("Delete selected remote playlists?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("This permanently removes ${selectedPlaylistIds.size} playlist(s), their imported track records, and their batch-job history.")
                    Text("Downloaded audio files are not automatically deleted.")
                    selectedNames.take(5).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    if (selectedNames.size > 5) Text("And ${selectedNames.size - 5} more…")
                }
            },
            confirmButton = {
                Button(onClick = {
                    val ids = selectedPlaylistIds
                    showDeleteConfirmation = false
                    selectionMode = false
                    selectedPlaylistIds = emptySet()
                    viewModel.deleteRemotePlaylists(ids)
                }) { Text("Delete permanently") }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirmation = false }) { Text("Cancel") } },
        )
    }

    if (showImport) {
        PlaylistImportDialog(
            viewModel = viewModel,
            preview = preview,
            onDismiss = {
                showImport = false
                viewModel.onUrlChange("")
            },
            onImported = { playlistId ->
                showImport = false
                onPlaylistClick(playlistId)
            },
        )
    }
}

@Composable
private fun DynamicPlaylistCard(
    playlist: DynamicPlaylistEntity,
    latestJob: BatchJobEntity?,
    selectionMode: Boolean,
    selected: Boolean,
    onToggleSelection: () -> Unit,
    onClick: () -> Unit,
) {
    Card(
        onClick = { if (selectionMode) onToggleSelection() else onClick() },
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(playlist.displayName, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (selectionMode) {
                    Checkbox(checked = selected, onCheckedChange = { onToggleSelection() })
                }
            }
            Text(
                "${providerLabel(playlist.provider)} • ${latestJob?.status?.displayName() ?: "Not imported yet"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(playlist.canonicalUrl, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (playlist.orderedEnabled) "Source order preference" else "Custom order preference", style = MaterialTheme.typography.labelMedium)
                Text(if (playlist.dynamicSyncEnabled) "Dynamic sync enabled" else "Manual import", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistImportDialog(
    viewModel: DynamicPlaylistViewModel,
    preview: PlaylistPreviewState,
    onDismiss: () -> Unit,
    onImported: (Long) -> Unit,
) {
    val options by viewModel.options.collectAsState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import a remote playlist") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().height(560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Paste a public playlist link. The app reads metadata first; no download starts until you confirm.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = preview.url,
                    onValueChange = viewModel::onUrlChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Playlist URL") },
                    placeholder = { Text("Spotify / YouTube / YouTube Music") },
                    singleLine = true,
                    enabled = !preview.isLoading,
                )
                OutlinedButton(
                    onClick = viewModel::previewPlaylist,
                    enabled = preview.url.isNotBlank() && !preview.isLoading,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (preview.isLoading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Rounded.Refresh, contentDescription = null)
                    Spacer(Modifier.size(8.dp))
                    Text(if (preview.isLoading) "Reading playlist…" else "Preview playlist")
                }
                preview.error?.let {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
                preview.message?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
                preview.manifest?.let { manifest ->
                    ManifestPreview(manifest)
                    Divider()
                    Text("Download settings", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("Format", style = MaterialTheme.typography.labelMedium)
                    listOf("audio_best" to "Best audio", "m4a" to "M4A audio", "opus" to "Opus audio", "mp4" to "Best MP4 video").forEach { (value, label) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                            androidx.compose.material3.RadioButton(
                                selected = options.formatPreference == value,
                                onClick = { viewModel.updateOptions(options.copy(formatPreference = value)) },
                            )
                        }
                    }
                    Text("Parallel downloads: ${options.concurrency}", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = options.concurrency.toFloat(),
                        onValueChange = { viewModel.updateOptions(options.copy(concurrency = it.toInt().coerceIn(1, 5))) },
                        valueRange = 1f..5f,
                        steps = 3,
                    )
                    SettingSwitch(
                        title = "Keep source order",
                        checked = options.orderedEnabled,
                        onCheckedChange = { viewModel.updateOptions(options.copy(orderedEnabled = it)) },
                    )
                    SettingSwitch(
                        title = "Enable dynamic sync",
                        checked = options.dynamicSyncEnabled,
                        onCheckedChange = { viewModel.updateOptions(options.copy(dynamicSyncEnabled = it)) },
                    )
                    if (options.dynamicSyncEnabled) {
                        Text(
                            "The preference is saved. Open the playlist details and press Sync now to reconcile it with its public source.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    viewModel.importPreview(onImported)
                },
                enabled = preview.manifest?.tracks?.isNotEmpty() == true &&
                    preview.error == null &&
                    !preview.isLoading,
            ) {
                if (preview.isLoading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                else Text("Start import")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ManifestPreview(manifest: PlaylistManifest) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(manifest.metadata.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "${providerLabel(manifest.identity.provider)} • ${manifest.tracks.size} tracks" +
                (manifest.metadata.creator?.let { " • $it" } ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        manifest.tracks.take(30).forEachIndexed { index, track ->
            Text(
                "${index + 1}. ${track.title}" + (track.creator?.let { " — $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (manifest.tracks.size > 30) {
            Text("And ${manifest.tracks.size - 30} more tracks…", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun SettingSwitch(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DynamicPlaylistDetailScreen(
    playlistId: Long,
    viewModel: DynamicPlaylistViewModel,
    onBack: () -> Unit,
    onPlayTracks: (List<MediaItemModel>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val detail by remember(viewModel, playlistId) { viewModel.observeJobDetail(playlistId) }
        .collectAsState(initial = PlaylistJobDetailState())
    val syncingPlaylistIds by viewModel.syncingPlaylistIds.collectAsState()
    val isSyncing = playlistId in syncingPlaylistIds
    val syncPhases by viewModel.syncPhases.collectAsState()
    val syncPhase = syncPhases[playlistId]
    val playlist = detail.playlist
    val archiveStats by viewModel.archiveStats.collectAsState()
    val integrityReports by viewModel.integrityReports.collectAsState()
    val maintenanceStats = archiveStats[playlistId]
    val integrityReport = integrityReports[playlistId]
    var showPurgeConfirmation by remember(playlistId) { mutableStateOf(false) }
    LaunchedEffect(playlistId, detail.entries.size) { viewModel.refreshMaintenance(playlistId) }
    val activeJob = detail.jobs.firstOrNull { it.status in activeDownloadStatuses }
    val currentJob = activeJob ?: detail.jobs.maxByOrNull { it.createdAt }
    val items = remember(detail.itemsNewestFirst, currentJob?.jobId) {
        detail.itemsNewestFirst.filter { it.jobId == currentJob?.jobId }
    }
    val itemsByEntry = remember(detail.itemsNewestFirst) {
        detail.itemsNewestFirst.distinctBy { it.entryId }.associateBy { it.entryId }
    }
    val jobsById = remember(detail.jobs) { detail.jobs.associateBy { it.jobId } }
    val message by viewModel.message.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }
    var selectedSort by remember(playlistId) { mutableStateOf(DynamicPlaylistSort.PLAYLIST) }
    val displayedEntries = remember(detail.entries, playlist?.orderedEnabled, selectedSort) {
        sortDynamicPlaylistEntries(detail.entries, playlist?.orderedEnabled ?: true, selectedSort)
    }
    val scope = rememberCoroutineScope()

    val playFrom: (Long?) -> Unit = { startEntryId ->
        scope.launch {
            val queue = viewModel.loadPlaybackQueue(playlistId, displayedEntries, startEntryId)
            if (queue.tracks.isNotEmpty()) {
                onPlayTracks(queue.tracks, queue.startIndex)
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(playlist?.displayName ?: "Playlist details", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        if (playlist == null) {
            Text("Playlist not found.", modifier = Modifier.padding(padding).padding(24.dp))
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    ArchiveAndIntegrityCard(
                        stats = maintenanceStats,
                        integrity = integrityReport,
                        onPurge = { showPurgeConfirmation = true },
                        onRecreateFolder = { viewModel.recreatePlaylistFolder(playlistId) },
                    )
                    PlaylistPreferences(
                        playlist = playlist,
                        viewModel = viewModel,
                        selectedSort = selectedSort,
                        onSortChange = { selectedSort = it },
                    )
                    Button(
                        onClick = { viewModel.syncPlaylist(playlistId) },
                        enabled = playlist.dynamicSyncEnabled && !isSyncing && activeJob == null,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.size(8.dp))
                        }
                        Text(
                            when (syncPhase) {
                                com.example.musicplayer.download.DynamicPlaylistSyncPhase.CHECKING_LOCAL_STATE -> "Checking playlist…"
                                com.example.musicplayer.download.DynamicPlaylistSyncPhase.FETCHING_MANIFEST -> "Fetching complete playlist…"
                                com.example.musicplayer.download.DynamicPlaylistSyncPhase.VALIDATING_MANIFEST -> "Validating playlist…"
                                com.example.musicplayer.download.DynamicPlaylistSyncPhase.RECONCILING -> "Updating playlist…"
                                com.example.musicplayer.download.DynamicPlaylistSyncPhase.ENQUEUING_DOWNLOADS -> "Queueing new tracks…"
                                else -> if (playlist.dynamicSyncEnabled) "Sync now" else "Enable Dynamic Sync to sync"
                            },
                        )
                    }
                    if (displayedEntries.any { it.mediaId != null }) {
                        Button(
                            onClick = { playFrom(null) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.size(8.dp))
                            Text("Play downloaded tracks")
                        }
                    }
                    if (detail.entries.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { viewModel.downloadMissingTracks(playlistId) },
                            enabled = activeJob == null && !isSyncing,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Download missing tracks") }
                    }
                    if (currentJob != null) {
                        JobSummary(currentJob, items)
                        JobActions(currentJob, items, viewModel, isSyncing)
                    }
                }
                items(displayedEntries, key = { it.entryId }) { entry ->
                    val jobItem = itemsByEntry[entry.entryId]
                    val itemJob = jobItem?.jobId?.let(jobsById::get)
                    val customReorderEnabled = !playlist.orderedEnabled && selectedSort == DynamicPlaylistSort.PLAYLIST
                    val index = displayedEntries.indexOfFirst { it.entryId == entry.entryId }
                    BatchEntryRow(
                        entry = entry,
                        jobItem = jobItem,
                        viewModel = viewModel,
                        canRetry = activeJob == null && !isSyncing &&
                            itemJob?.status in setOf(BatchJobStatus.COMPLETED_WITH_ERRORS, BatchJobStatus.FAILED),
                        canChooseMatch = !isSyncing && (activeJob == null || activeJob.jobId == itemJob?.jobId),
                        canDownload = activeJob == null && !isSyncing && entry.mediaId == null &&
                            (jobItem == null || jobItem.status in restartableMissingStatuses),
                        onDownload = { viewModel.downloadMissingTracks(playlistId, entry.entryId) },
                        onPlay = { playFrom(entry.entryId) },
                        canMoveUp = customReorderEnabled && index > 0,
                        canMoveDown = customReorderEnabled && index < displayedEntries.lastIndex,
                        onMoveUp = {
                            val reordered = displayedEntries.toMutableList()
                            reordered.add(index - 1, reordered.removeAt(index))
                            viewModel.reorderCustomEntries(playlistId, reordered.map { it.entryId })
                        },
                        onMoveDown = {
                            val reordered = displayedEntries.toMutableList()
                            reordered.add(index + 1, reordered.removeAt(index))
                            viewModel.reorderCustomEntries(playlistId, reordered.map { it.entryId })
                        },
                    )
                }
                if (displayedEntries.isEmpty()) {
                    item { Text("No playlist tracks have been imported yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
    if (showPurgeConfirmation && maintenanceStats != null) {
        AlertDialog(
            onDismissRequest = { showPurgeConfirmation = false },
            title = { Text("Permanently purge archived tracks?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${maintenanceStats.archivedOccurrences} archived occurrences • ${maintenanceStats.uniqueFiles} unique files")
                    Text("Storage represented: ${formatArchiveBytes(maintenanceStats.totalBytes)}")
                    Text("${maintenanceStats.sharedFiles} files are referenced by another playlist and will be retained.")
                    if (maintenanceStats.missingFiles > 0) Text("${maintenanceStats.missingFiles} files are already missing; their stale archive mappings can be cleaned.")
                    Text("Files outside this playlist's managed folder are never deleted.")
                }
            },
            confirmButton = {
                Button(onClick = {
                    showPurgeConfirmation = false
                    viewModel.purgeArchived(playlistId)
                }) { Text("Purge archive") }
            },
            dismissButton = { TextButton(onClick = { showPurgeConfirmation = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ArchiveAndIntegrityCard(
    stats: DynamicPlaylistArchiveStats?,
    integrity: DynamicPlaylistIntegrityReport?,
    onPurge: () -> Unit,
    onRecreateFolder: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("Archive & storage", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (stats == null) {
                Text("Checking archived tracks…", style = MaterialTheme.typography.bodySmall)
            } else {
                Text("${stats.archivedOccurrences} archived tracks • ${formatArchiveBytes(stats.totalBytes)}")
                Text("${stats.sharedFiles} shared files protected • ${stats.missingFiles} already missing",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!stats.storageAccessAvailable) {
                    Text("Full storage access is required to inspect or purge archived files.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                OutlinedButton(onClick = onPurge, enabled = stats.archivedOccurrences > 0 && stats.storageAccessAvailable, modifier = Modifier.fillMaxWidth()) {
                    Text("Review and purge archive")
                }
            }
            integrity?.let { report ->
                val folderText = when (report.folderAvailability) {
                    DynamicPlaylistFolderAvailability.AVAILABLE -> "Playlist folder available"
                    DynamicPlaylistFolderAvailability.MISSING -> "Playlist folder is missing"
                    DynamicPlaylistFolderAvailability.UNKNOWN -> "Playlist folder access is unknown"
                }
                Text(folderText, style = MaterialTheme.typography.bodySmall,
                    color = if (report.folderAvailability == DynamicPlaylistFolderAvailability.MISSING) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                if (report.folderAvailability == DynamicPlaylistFolderAvailability.MISSING) {
                    OutlinedButton(onClick = onRecreateFolder, modifier = Modifier.fillMaxWidth()) {
                        Text("Recreate playlist folder")
                    }
                }
                Text("Integrity: ${report.mismatchedJobEntryMappings} job links • ${report.completedItemsWithMissingFiles} missing outputs • ${report.invalidEntryMediaLinks} invalid media links",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (report.folderAvailability == DynamicPlaylistFolderAvailability.UNKNOWN) {
                    Text("Storage may be inaccessible. Playlist metadata and media were left untouched.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun formatArchiveBytes(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    else -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
}


@Composable
private fun PlaylistPreferences(
    playlist: DynamicPlaylistEntity,
    viewModel: DynamicPlaylistViewModel,
    selectedSort: DynamicPlaylistSort,
    onSortChange: (DynamicPlaylistSort) -> Unit,
) {
    var dynamic by remember(playlist.playlistId, playlist.dynamicSyncEnabled) {
        mutableStateOf(playlist.dynamicSyncEnabled)
    }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Playback order", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = {
                    viewModel.updatePlaylistPreferences(playlist.playlistId, true, dynamic)
                    onSortChange(DynamicPlaylistSort.PLAYLIST)
                }) { Text(if (playlist.orderedEnabled) "✓ Source" else "Source") }
                TextButton(onClick = {
                    viewModel.updatePlaylistPreferences(playlist.playlistId, false, dynamic)
                    onSortChange(DynamicPlaylistSort.PLAYLIST)
                }) { Text(if (!playlist.orderedEnabled) "✓ Custom" else "Custom") }
            }
            Text("Temporary sort", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                listOf(
                    "Title" to DynamicPlaylistSort.TITLE,
                    "Artist" to DynamicPlaylistSort.CREATOR,
                    "Duration" to DynamicPlaylistSort.DURATION,
                ).forEach { (label, sort) ->
                    TextButton(onClick = { onSortChange(sort) }) {
                        Text(if (selectedSort == sort) "✓ $label" else label)
                    }
                }
            }
            Text(
                if (selectedSort == DynamicPlaylistSort.PLAYLIST) {
                    if (playlist.orderedEnabled) "Tracks follow the provider's original order."
                    else "Use the arrows on tracks to save your custom order."
                } else {
                    "This sort only changes the current view and Play queue. It does not overwrite source or custom order."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SettingSwitch("Enable dynamic sync", dynamic) {
                dynamic = it
                viewModel.updatePlaylistPreferences(playlist.playlistId, playlist.orderedEnabled, it)
            }
            if (dynamic) Text(
                "Press Sync now to compare this playlist with its public source. No automatic background polling is performed.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun JobSummary(job: BatchJobEntity, items: List<BatchJobItemEntity>) {
    val completed = items.count { it.status == BatchJobItemStatus.SUCCEEDED }
    val failed = items.count { it.status == BatchJobItemStatus.FAILED }
    val total = items.size
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val active = items.count {
                it.status == BatchJobItemStatus.MATCHING ||
                    it.status == BatchJobItemStatus.DOWNLOADING ||
                    it.status == BatchJobItemStatus.QUEUED
            }
            val waiting = items.count {
                it.status == BatchJobItemStatus.PENDING ||
                    it.status == BatchJobItemStatus.RETRY_WAIT
            }
            val awaitingSelection = items.count { it.status == BatchJobItemStatus.AWAITING_SELECTION }
            Text("Playlist download progress", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(job.status.displayName(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            Text("$completed of $total tracks downloaded • $active active • $waiting waiting • $failed failed",
                style = MaterialTheme.typography.bodySmall)
            if (awaitingSelection > 0) {
                Text("$awaitingSelection track(s) need a YouTube match selection below.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            androidx.compose.material3.LinearProgressIndicator(
                progress = if (total == 0) 0f else (completed + failed + items.count { it.status == BatchJobItemStatus.SKIPPED || it.status == BatchJobItemStatus.CANCELLED }).toFloat() / total,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Parallel downloads: ${job.concurrencyLimit} • Format: ${job.formatPreference}", style = MaterialTheme.typography.labelSmall)
            job.lastError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun JobActions(
    job: BatchJobEntity,
    items: List<BatchJobItemEntity>,
    viewModel: DynamicPlaylistViewModel,
    isSyncing: Boolean,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (job.status == BatchJobStatus.PAUSED_RATE_LIMITED) {
            Button(onClick = { viewModel.resumePausedJob(job.jobId) }) { Text("Resume job") }
        }
        if (job.status in setOf(BatchJobStatus.QUEUED, BatchJobStatus.RUNNING, BatchJobStatus.PAUSED_RATE_LIMITED)) {
            OutlinedButton(onClick = { viewModel.cancelJob(job.jobId) }) { Text("Cancel job") }
        }
        if (job.status == BatchJobStatus.FAILED && job.lastError != null) {
            Button(onClick = { viewModel.restartJob(job.jobId) }, enabled = !isSyncing) { Text("Retry remaining") }
        } else if (job.status in setOf(BatchJobStatus.FAILED, BatchJobStatus.COMPLETED_WITH_ERRORS) &&
            items.any { it.status == BatchJobItemStatus.FAILED }
        ) {
            Button(onClick = { viewModel.retryFailedItems(job.jobId) }, enabled = !isSyncing) {
                Text("Retry failed tracks")
            }
        }
    }
}

@Composable
private fun BatchEntryRow(
    entry: DynamicPlaylistEntryEntity,
    jobItem: BatchJobItemEntity?,
    viewModel: DynamicPlaylistViewModel,
    canRetry: Boolean,
    canChooseMatch: Boolean,
    canDownload: Boolean,
    onDownload: () -> Unit,
    onPlay: () -> Unit,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(entry.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    entry.creator?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                if (entry.mediaId != null) {
                    TextButton(onClick = onPlay) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Text("Play")
                    }
                }
                if (canMoveUp || canMoveDown) {
                    Column {
                        IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move track up")
                        }
                        IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move track down")
                        }
                    }
                }
            }
            Text(
                when {
                    jobItem == null -> if (entry.mediaId == null) "Ready to download" else "Downloaded"
                    jobItem.status == BatchJobItemStatus.SUCCEEDED && entry.mediaId == null -> "Downloaded file missing"
                    else -> "${jobItem.status.displayName()} • attempt ${jobItem.attemptCount}"
                },
                style = MaterialTheme.typography.labelMedium,
                color = when (jobItem?.status) {
                    BatchJobItemStatus.FAILED -> MaterialTheme.colorScheme.error
                    BatchJobItemStatus.SUCCEEDED -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            jobItem?.lastErrorMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            if (canDownload) {
                OutlinedButton(onClick = onDownload) { Text("Download track") }
            }
            if (jobItem?.status == BatchJobItemStatus.FAILED && canRetry) {
                OutlinedButton(onClick = { viewModel.retryItem(jobItem.jobId, entry.entryId) }) { Text("Retry this track") }
            }
            if (jobItem?.status == BatchJobItemStatus.AWAITING_SELECTION) {
                val snapshot = viewModel.decodeCandidates(entry)
                snapshot?.candidates?.forEach { candidate ->
                    OutlinedButton(
                        onClick = { viewModel.selectCandidate(jobItem.jobId, entry.entryId, candidate.candidateId) },
                        enabled = canChooseMatch,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "Choose: ${candidate.video.title} • ${(candidate.score * 100).toInt()}%",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

internal val activeDownloadStatuses = setOf(
    BatchJobStatus.QUEUED, BatchJobStatus.RUNNING, BatchJobStatus.PAUSED_RATE_LIMITED,
)

private val restartableMissingStatuses = setOf(
    BatchJobItemStatus.CANCELLED, BatchJobItemStatus.SKIPPED, BatchJobItemStatus.SUCCEEDED,
)

private fun providerLabel(provider: SourceProvider): String = when (provider) {
    SourceProvider.SPOTIFY -> "Spotify"
    SourceProvider.YOUTUBE -> "YouTube"
    SourceProvider.YOUTUBE_MUSIC -> "YouTube Music"
}

private fun BatchJobStatus.displayName(): String = when (this) {
    BatchJobStatus.QUEUED -> "Queued"
    BatchJobStatus.RUNNING -> "Downloading"
    BatchJobStatus.PAUSED_RATE_LIMITED -> "Paused by provider rate limit"
    BatchJobStatus.COMPLETED -> "Completed"
    BatchJobStatus.COMPLETED_WITH_ERRORS -> "Completed with issues"
    BatchJobStatus.FAILED -> "Failed"
    BatchJobStatus.CANCELLED -> "Cancelled"
}

private fun BatchJobItemStatus.displayName(): String = when (this) {
    BatchJobItemStatus.PENDING -> "Waiting"
    BatchJobItemStatus.MATCHING -> "Finding YouTube match"
    BatchJobItemStatus.AWAITING_SELECTION -> "Choose a YouTube match"
    BatchJobItemStatus.QUEUED -> "Queued"
    BatchJobItemStatus.DOWNLOADING -> "Downloading"
    BatchJobItemStatus.RETRY_WAIT -> "Waiting to retry"
    BatchJobItemStatus.SUCCEEDED -> "Downloaded"
    BatchJobItemStatus.FAILED -> "Failed"
    BatchJobItemStatus.SKIPPED -> "Skipped"
    BatchJobItemStatus.CANCELLED -> "Cancelled"
}
