package com.example.musicplayer.ui.dynamicplaylists

// Context: Remote playlist list, bulk deletion and import.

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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.musicplayer.data.local.entity.BatchJobEntity
import com.example.musicplayer.data.local.entity.BatchJobStatus
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntity
import com.example.musicplayer.data.source.PlaylistManifest
import com.example.musicplayer.data.source.SourceProvider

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

internal val activeDownloadStatuses = setOf(
    BatchJobStatus.QUEUED, BatchJobStatus.RUNNING, BatchJobStatus.PAUSED_RATE_LIMITED,
)

private fun providerLabel(provider: SourceProvider): String = when (provider) {
    SourceProvider.SPOTIFY -> "Spotify"
    SourceProvider.YOUTUBE -> "YouTube"
    SourceProvider.YOUTUBE_MUSIC -> "YouTube Music"
}
