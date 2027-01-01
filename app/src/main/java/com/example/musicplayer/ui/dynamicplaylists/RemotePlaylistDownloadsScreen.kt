package com.example.musicplayer.ui.dynamicplaylists

// Context: Remote playlist download status and actions.

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.musicplayer.data.local.entity.BatchJobItemStatus
import com.example.musicplayer.data.local.entity.BatchJobStatus
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemotePlaylistDownloadsScreen(
    viewModel: DynamicPlaylistViewModel,
    onBack: () -> Unit,
    onPlaylistClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val jobs by viewModel.jobs.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.clearMessage()
        }
    }
    val withDownloads = playlists.filter { playlist ->
        jobs.any { it.dynamicPlaylistId == playlist.playlistId }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Remote playlist downloads") },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        if (withDownloads.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(28.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(44.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    "No remote playlist downloads",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Import a remote playlist from Playlists to see its download progress here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(withDownloads, key = { it.playlistId }) { playlist ->
                    val playlistJobs = jobs.filter { it.dynamicPlaylistId == playlist.playlistId }
                        .sortedByDescending { it.createdAt }
                    val activeJob = playlistJobs.firstOrNull { it.status in activeDownloadStatuses }
                    val latest = activeJob ?: playlistJobs.first()
                    val detail by remember(viewModel, playlist.playlistId) { viewModel.observeJobDetail(playlist.playlistId) }
                        .collectAsStateWithLifecycle(initialValue = PlaylistJobDetailState())
                    val entryIds = detail.entries.map { it.entryId }.toSet()
                    val jobItems = detail.itemsNewestFirst.distinctBy { it.entryId }.filter { it.entryId in entryIds }
                    val playable by remember(viewModel, playlist.playlistId) {
                        viewModel.observeMediaById(playlist.playlistId)
                    }.collectAsStateWithLifecycle(initialValue = emptyMap())
                    val completed = detail.entries.count { it.mediaId in playable }
                    val failed = jobItems.count { it.status == BatchJobItemStatus.FAILED }
                    val awaitingSelection = jobItems.count {
                        it.status == BatchJobItemStatus.AWAITING_SELECTION
                    }
                    val activeItems = jobItems.filter {
                        it.status == BatchJobItemStatus.MATCHING ||
                            it.status == BatchJobItemStatus.DOWNLOADING
                    }
                    var showAllTracks by rememberSaveable(playlist.playlistId) { mutableStateOf(false) }
                    val transfers = observeTrackTransfers(viewModel, activeJob)
                    val entriesById = detail.entries.associateBy { it.entryId }
                    val retryAt = jobItems.filter {
                        it.jobId == latest.jobId && it.status == BatchJobItemStatus.RETRY_WAIT && it.lastErrorCode == "RATE_LIMITED"
                    }.mapNotNull { it.nextRetryAt }.maxOrNull()
                    var currentTime by remember(latest.jobId) {
                        mutableLongStateOf(System.currentTimeMillis())
                    }
                    val lifecycle = LocalLifecycleOwner.current.lifecycle
                    LaunchedEffect(lifecycle, latest.jobId, latest.status, retryAt) {
                        if (latest.status == BatchJobStatus.PAUSED_RATE_LIMITED && retryAt != null) {
                            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                                do {
                                    currentTime = System.currentTimeMillis()
                                    if (currentTime >= retryAt) break
                                    delay(1_000)
                                } while (true)
                            }
                        }
                    }
                    val remainingSeconds = retryAt?.let {
                        ((it - currentTime).coerceAtLeast(0L) + 999L) / 1_000L
                    }
                    val statusLabel = when (latest.status) {
                        BatchJobStatus.COMPLETED_WITH_ERRORS -> "Completed with errors"
                        BatchJobStatus.PAUSED_RATE_LIMITED -> "Paused by provider rate limit"
                        else -> latest.status.name.lowercase().replace('_', ' ')
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable {
                            onPlaylistClick(playlist.playlistId)
                        },
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        ),
                    ) {
                        Column(
                            Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                playlist.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                statusLabel,
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Text(
                                latest.kind.name.lowercase().replace('_', ' '),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "$completed of ${detail.entries.size} tracks downloaded • ${activeItems.size} active • " +
                                    "$failed failed • $awaitingSelection awaiting match",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            PlaylistSpeed(transfers)
                            if (jobItems.isNotEmpty()) {
                                TextButton(onClick = { showAllTracks = !showAllTracks }) {
                                    Text(if (showAllTracks) "Hide track statuses" else "Show all track statuses")
                                }
                            }
                            val visibleItems = if (showAllTracks) jobItems else activeItems
                            visibleItems.forEach { item ->
                                entriesById[item.entryId]?.let { entry ->
                                    Text(entry.title, style = MaterialTheme.typography.bodyMedium)
                                    TrackTransferStatus(item, item.transferFrom(transfers), entry.mediaId in playable)
                                }
                            }
                            if (latest.status == BatchJobStatus.PAUSED_RATE_LIMITED) {
                                Text(
                                    remainingSeconds?.let { "Provider cooldown: ${it}s remaining" }
                                        ?: "Provider cooldown is active",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                TextButton(
                                    onClick = { viewModel.resumePausedJob(latest.jobId) },
                                    enabled = (remainingSeconds ?: 0L) == 0L,
                                ) {
                                    Text("Resume")
                                }
                            }
                            if (activeJob == null && (failed > 0 || completed + awaitingSelection < detail.entries.size)) {
                                TextButton(onClick = { viewModel.downloadMissingTracks(playlist.playlistId) }) {
                                    Text("Download missing tracks")
                                }
                            }
                            Text(
                                "Open playlist downloads",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}
