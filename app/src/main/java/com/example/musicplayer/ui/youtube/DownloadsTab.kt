package com.example.musicplayer.ui.youtube

// Context: Single-item download list and progress interactions.

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import com.example.musicplayer.download.DownloadItemState
import com.example.musicplayer.download.TransferStats
import com.example.musicplayer.ui.components.formatBytes
import java.util.UUID

/**
 * WorkManager-backed download queue tab displaying real-time transfer progress, muxing stage,
 * cancel/retry/delete controls, and instant offline playback for completed tracks.
 */
@Composable
fun DownloadsTab(
    downloads: List<DownloadItemState>,
    onCancel: (UUID) -> Unit,
    onRetry: (UUID) -> Unit,
    onDelete: (UUID) -> Unit,
    onPlayOffline: (String) -> Unit,
    onClearCompleted: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (downloads.isEmpty()) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudDownload,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f),
                modifier = Modifier.size(64.dp),
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "No downloads yet",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Search in Browse and tap Download to save 4K video or M4A audio offline.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val hasFinished = downloads.any { it.workState.isFinished }

    Column(modifier = modifier.fillMaxSize()) {
        if (hasFinished) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onClearCompleted) {
                    Text("Clear Finished")
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(
                items = downloads,
                key = { it.workId },
            ) { item ->
                DownloadItemCard(
                    item = item,
                    onCancel = { onCancel(item.workId) },
                    onRetry = { onRetry(item.workId) },
                    onDelete = { onDelete(item.workId) },
                    onPlayOffline = {
                        item.outputPath?.let(onPlayOffline)
                    },
                )
            }
        }
    }
}

@Composable
private fun DownloadItemCard(
    item: DownloadItemState,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
    onPlayOffline: () -> Unit,
) {
    val isActive = !item.workState.isFinished
    val isSucceeded = item.workState == WorkInfo.State.SUCCEEDED
    val isFailed = item.workState == WorkInfo.State.FAILED
    val isCancelled = item.workState == WorkInfo.State.CANCELLED

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = buildString {
                        if (item.formatLabel.isNotBlank()) append("${item.formatLabel} • ")
                        append(item.stage)
                        if (!isActive && item.bytesDownloaded > 0L) {
                            append(" • ${formatBytes(item.bytesDownloaded)}")
                            if (item.totalBytes > 0L) {
                                append(" / ${formatBytes(item.totalBytes)}")
                            }
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isFailed) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                when {
                    isActive -> {
                        IconButton(onClick = onCancel) {
                            Icon(
                                imageVector = Icons.Rounded.Cancel,
                                contentDescription = "Cancel download",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    isSucceeded -> {
                        IconButton(onClick = onPlayOffline) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Play offline",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Completed",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp),
                        )
                        IconButton(onClick = onDelete) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete download entry",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    isFailed || isCancelled -> {
                        if (item.canRetry) {
                            IconButton(onClick = onRetry) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Retry download",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = "Failed",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                        IconButton(onClick = onDelete) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete download entry",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (isActive) {
                val stats = TransferStats(item.bytesDownloaded, item.totalBytes, item.bytesPerSecond)
                val indicator = Modifier.fillMaxWidth().height(4.dp)
                if (item.workState == WorkInfo.State.RUNNING && stats.percent != null) {
                    LinearProgressIndicator(
                        progress = { item.progressPercent.coerceIn(0, 100) / 100f },
                        modifier = indicator,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                } else {
                    LinearProgressIndicator(modifier = indicator)
                }
                val detail = buildList {
                    if (item.workState == WorkInfo.State.RUNNING) {
                        stats.percent?.let { add("$it%") }
                        if (stats.bytes > 0 || stats.total > 0) add(stats.details())
                        if (item.attempt > 1) add("Attempt ${item.attempt}")
                    } else if (item.attempt > 0) add("Waiting to retry")
                }
                if (detail.isNotEmpty()) {
                    Text(detail.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                }
            }

            if (isFailed && !item.errorMessage.isNullOrBlank()) {
                Text(
                    text = item.errorMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
