package com.example.musicplayer.ui.dynamicplaylists

// Context: Remote playlist list, bulk deletion and import.

import com.example.musicplayer.ui.components.SortChipBar
import com.example.musicplayer.data.youtube.audioFormatName
import com.example.musicplayer.download.PlaylistFormats
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.layout.Box
import com.example.musicplayer.ui.components.collectWhileStarted
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.musicplayer.data.local.entity.BatchJobStatus
import com.example.musicplayer.data.source.PlaylistManifest
import com.example.musicplayer.data.source.SourceProvider
import com.example.musicplayer.ui.playlists.PlaylistSummaryRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RemotePlaylistSection(
    viewModel: DynamicPlaylistViewModel,
    onPlaylistClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    grid: Boolean = false,
    active: Boolean = true,
) {
    val playlists by remember(viewModel) { viewModel.observePlaylistSummaries() }.collectWhileStarted(emptyList())
    val metadata by viewModel.playlists.collectWhileStarted(emptyList())
    val artwork by viewModel.playlistArtwork.collectWhileStarted(emptyMap())
    val syncing by viewModel.syncingPlaylistIds.collectWhileStarted(emptySet())
    val prefs = LocalContext.current.getSharedPreferences("section_sort_preferences", android.content.Context.MODE_PRIVATE)
    var sort by rememberSaveable { mutableStateOf(prefs.getString("selected:playlists-remote", "NAME") ?: "NAME") }
    var descending by rememberSaveable { mutableStateOf(prefs.getBoolean("direction:playlists-remote", false)) }
    val metadataById = remember(metadata) { metadata.associateBy { it.playlistId } }
    val displayed = remember(playlists, metadataById, sort, descending) {
        val sorted = when (sort) {
            "PLATFORM" -> playlists.sortedBy { metadataById[it.playlistId]?.provider?.name.orEmpty() }
            "SYNC_STATUS" -> playlists.sortedBy { metadataById[it.playlistId]?.dynamicSyncEnabled == true }
            "RECENT" -> playlists.sortedBy { metadataById[it.playlistId]?.updatedAt ?: 0L }
            "TRACK_COUNT" -> playlists.sortedBy { it.trackCount }
            else -> playlists.sortedBy { it.name.lowercase() }
        }
        if (descending) sorted.reversed() else sorted
    }
    val preview by viewModel.preview.collectWhileStarted(PlaylistPreviewState())
    val message by viewModel.message.collectWhileStarted(null)
    var showImport by rememberSaveable { mutableStateOf(false) }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selection by rememberSaveable { mutableStateOf<List<Long>>(emptyList()) }
    var showDeleteConfirmation by rememberSaveable { mutableStateOf(false) }
    val snackbarHost = remember { SnackbarHostState() }
    val selectedPlaylists = playlists.filter { it.playlistId in selection }

    fun endSelection() {
        selectionMode = false
        selection = emptyList()
    }

    BackHandler(enabled = active && selectionMode && !showImport && !showDeleteConfirmation, onBack = ::endSelection)
    LaunchedEffect(active) { if (!active) endSelection() }
    LaunchedEffect(message) {
        val current = message ?: return@LaunchedEffect
        snackbarHost.showSnackbar(current)
        viewModel.clearMessage()
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHost) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (selectionMode) {
                    TextButton(onClick = ::endSelection) { Text("Cancel") }
                    TextButton(onClick = {
                        selection = if (selectedPlaylists.size == playlists.size) emptyList()
                        else playlists.map { it.playlistId }
                    }) { Text(if (selectedPlaylists.size == playlists.size) "Clear all" else "Select all") }
                    Spacer(Modifier.weight(1f))
                    IconButton(
                        enabled = selectedPlaylists.isNotEmpty(),
                        onClick = { showDeleteConfirmation = true },
                    ) {
                        Icon(Icons.Rounded.Delete, "Delete ${selectedPlaylists.size} selected playlists")
                    }
                } else {
                    if (playlists.isNotEmpty()) {
                        TextButton(onClick = { selectionMode = true }) { Text("Select") }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { showImport = true }) {
                        Icon(Icons.Rounded.Link, contentDescription = "Import remote playlist")
                        Spacer(Modifier.size(8.dp))
                        Text("Import playlist")
                    }
                }
            }

            SortChipBar(
                sectionKey = "playlists-remote",
                options = listOf("NAME" to "Name", "PLATFORM" to "Platform", "SYNC_STATUS" to "Sync status", "RECENT" to "Recent", "TRACK_COUNT" to "Song count"),
                selectedKey = sort, descending = descending, onSelect = { sort = it },
                onToggleDirection = { descending = !descending; prefs.edit().putBoolean("direction:playlists-remote", descending).apply() },
            )
            if (playlists.isEmpty()) {
                Text("No remote playlists yet", Modifier.padding(24.dp), style = MaterialTheme.typography.bodyMedium)
            } else {
                LazyVerticalGrid(columns = if (grid) GridCells.Adaptive(156.dp) else GridCells.Fixed(1), contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(displayed, key = { it.playlistId }) { playlist ->
                        val selected = playlist.playlistId in selection
                        val toggle = {
                            selection = if (selected) selection - playlist.playlistId else selection + playlist.playlistId
                        }
                        val selectionControl: (@Composable () -> Unit)? = if (selectionMode) {
                            { Checkbox(checked = selected, onCheckedChange = null) }
                        } else {
                            val meta = metadataById[playlist.playlistId]
                            val actions: @Composable () -> Unit = {
                                var menu by remember { mutableStateOf(false) }
                                Box {
                                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Actions for ${playlist.name}") }
                                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                        DropdownMenuItem(text = { Text("Open playlist") }, onClick = { menu = false; onPlaylistClick(playlist.playlistId) })
                                        DropdownMenuItem(text = { Text("Sync now") }, enabled = meta?.dynamicSyncEnabled == true && playlist.playlistId !in syncing, onClick = { menu = false; viewModel.syncPlaylist(playlist.playlistId) })
                                        DropdownMenuItem(text = { Text(if (meta?.dynamicSyncEnabled == true) "Disable dynamic sync" else "Enable dynamic sync") }, enabled = meta != null && playlist.playlistId !in syncing, onClick = { menu = false; meta?.let { viewModel.setDynamicSync(playlist.playlistId, !it.dynamicSyncEnabled) } })
                                        DropdownMenuItem(text = { Text("Delete playlist") }, onClick = { menu = false; selection = listOf(playlist.playlistId); selectionMode = true; showDeleteConfirmation = true })
                                    }
                                }
                            }
                            actions
                        }
                        PlaylistSummaryRow(
                            name = playlist.name,
                            trackCount = playlist.trackCount,
                            onClick = { if (selectionMode) toggle() else onPlaylistClick(playlist.playlistId) },
                            selected = if (selectionMode) selected else null,
                            trailingContent = selectionControl,
                            artwork = artwork[playlist.playlistId].orEmpty(),
                            grid = grid,
                            onLongPress = { selectionMode = true; if (playlist.playlistId !in selection) selection = selection + playlist.playlistId },
                        )
                    }
                }
            }
        }
    }

    if (showDeleteConfirmation) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmation = false },
            title = { Text("Delete selected remote playlists?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("This removes ${selectedPlaylists.size} playlists, their track lists and download history. Downloaded audio files are kept.")
                    selectedPlaylists.take(5).forEach { Text(it.name, style = MaterialTheme.typography.bodySmall) }
                    if (selectedPlaylists.size > 5) Text("And ${selectedPlaylists.size - 5} more…")
                }
            },
            confirmButton = {
                Button(enabled = selectedPlaylists.isNotEmpty(), onClick = {
                    showDeleteConfirmation = false
                    viewModel.deleteRemotePlaylists(selectedPlaylists.map { it.playlistId }.toSet())
                    endSelection()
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaylistImportDialog(
    viewModel: DynamicPlaylistViewModel,
    preview: PlaylistPreviewState,
    onDismiss: () -> Unit,
    onImported: (Long) -> Unit,
) {
    val options by viewModel.options.collectWhileStarted(PlaylistImportOptions())
    val formats by viewModel.formats.collectWhileStarted(PlaylistFormats())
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
                    PlaylistFormatOptions(viewModel, options, formats, preview.isLoading)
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
                    preview.error == null && !formats.checking &&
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
private fun PlaylistFormatOptions(
    viewModel: DynamicPlaylistViewModel,
    options: PlaylistImportOptions,
    formats: PlaylistFormats,
    busy: Boolean,
) {
    val choice = options.formatPreference
    val fallback = choice.startsWith("prefer:")
    val selected = if (fallback) "source:" + choice.substringAfter(':') else choice
    val rows = buildList {
        add("audio_best" to "Best available audio")
        formats.counts.toSortedMap().forEach { (key, count) ->
            add("source:$key" to "${audioFormatName(key)} · $count of ${formats.total}")
        }
        add("mp4" to "Best MP4 video")
    }
    rows.forEach { (value, label) ->
        Row(
            Modifier.fillMaxWidth().selectable(
                selected = selected == value, enabled = !busy, role = Role.RadioButton,
                onClick = { viewModel.updateOptions(options.copy(formatPreference = value)) },
            ).padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            androidx.compose.material3.RadioButton(selected = selected == value, onClick = null)
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (selected.startsWith("source:")) {
        SettingSwitch(
            title = "Use best audio if unavailable",
            checked = fallback,
            onCheckedChange = {
                val prefix = if (it) "prefer:" else "source:"
                viewModel.updateOptions(options.copy(formatPreference = prefix + selected.substringAfter(':')))
            },
        )
        if (!fallback) Text(
            "Tracks missing this format will be marked unavailable. You can retry them later.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (formats.checking) {
        Text("Checking audio formats · ${formats.checked} of ${formats.total}")
        TextButton(onClick = viewModel::cancelFormatCheck) { Text("Stop checking") }
    } else {
        OutlinedButton(onClick = viewModel::checkAudioFormats, enabled = !busy) {
            Text(if (formats.total == 0) "Check audio formats" else "Check formats again")
        }
        val message = when {
            formats.paused -> "Provider cooldown. Showing results for ${formats.checked} of ${formats.total} tracks."
            formats.total == 0 -> "Optional. Checks each track before import. Large playlists can take a while."
            formats.unresolved > 0 -> "Couldn’t verify ${formats.unresolved} tracks. Counts include confirmed formats only."
            formats.counts.isEmpty() -> "No direct audio files found."
            else -> "Counts show tracks offering each format. Drop selects the highest available bitrate in that format."
        }
        Text(message, style = MaterialTheme.typography.bodySmall)
    }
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
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

internal val activeDownloadStatuses = setOf(
    BatchJobStatus.QUEUED, BatchJobStatus.RUNNING, BatchJobStatus.PAUSED_RATE_LIMITED,
)

private fun providerLabel(provider: SourceProvider): String = when (provider) {
    SourceProvider.SPOTIFY -> "Spotify"
    SourceProvider.YOUTUBE -> "YouTube"
    SourceProvider.YOUTUBE_MUSIC -> "YouTube Music"
}
