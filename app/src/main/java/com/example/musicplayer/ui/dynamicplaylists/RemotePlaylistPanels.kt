package com.example.musicplayer.ui.dynamicplaylists

// Context: Download status, recovery controls and archive panels for remote playlists.

import com.example.musicplayer.ui.components.collectWhileStarted
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import com.example.musicplayer.data.youtube.audioFormatName
import com.example.musicplayer.download.TransferStats
import com.example.musicplayer.download.transferSize
import com.example.musicplayer.download.BatchTransferPhase
import com.example.musicplayer.download.BatchTransferProgress
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.musicplayer.data.local.entity.BatchJobEntity
import com.example.musicplayer.data.local.entity.BatchJobItemEntity
import com.example.musicplayer.data.local.entity.BatchJobItemStatus
import com.example.musicplayer.data.local.entity.BatchJobStatus
import com.example.musicplayer.download.DynamicPlaylistArchiveStats
import com.example.musicplayer.download.DynamicPlaylistFolderAvailability
import com.example.musicplayer.download.DynamicPlaylistIntegrityReport

@Composable
internal fun ArchiveAndIntegrityCard(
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

internal fun formatArchiveBytes(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    else -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
}


@Composable
internal fun observeTrackTransfers(
    viewModel: DynamicPlaylistViewModel,
    job: BatchJobEntity?,
): Map<Long, BatchTransferProgress> {
    if (job?.status != BatchJobStatus.RUNNING) return emptyMap()
    return key(job.jobId) {
        val progress by remember(viewModel, job.jobId) { viewModel.observeTransfers(job.jobId) }
            .collectWhileStarted(emptyMap())
        progress
    }
}

internal fun BatchJobItemEntity?.transferFrom(transfers: Map<Long, BatchTransferProgress>) =
    this?.takeIf { it.status == BatchJobItemStatus.DOWNLOADING }?.let { item ->
        transfers[item.itemId]?.takeIf { it.attempt == item.attemptCount }
    }

@Composable
internal fun TrackTransferStatus(
    item: BatchJobItemEntity?,
    progress: BatchTransferProgress?,
    playable: Boolean = false,
) {
    val phase = progress?.phase
    val status = when (phase) {
        BatchTransferPhase.PREPARING -> "Preparing download"
        BatchTransferPhase.FILE -> "Downloading"
        BatchTransferPhase.VIDEO -> "Downloading video"
        BatchTransferPhase.AUDIO -> "Downloading audio"
        BatchTransferPhase.PROCESSING -> "Processing file"
        null -> if (playable) "Downloaded" else when (item?.status) {
            null -> "Ready to download"
            BatchJobItemStatus.SUCCEEDED -> "Local audio unavailable"
            BatchJobItemStatus.DOWNLOADING -> "Preparing download"
            else -> item.status.displayName()
        }
    }
    val fraction = progress?.fraction
    val stats = progress?.let { TransferStats(it.bytes, it.totalBytes, it.bytesPerSecond) }
    val detail = stats?.percent?.let { " · $it%" }.orEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(status + detail, style = MaterialTheme.typography.bodySmall)
        if (stats != null && (stats.bytes > 0 || stats.total > 0)) {
            Text(stats.details(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (item?.status == BatchJobItemStatus.DOWNLOADING ||
            item?.status == BatchJobItemStatus.MATCHING
        ) {
            if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun PlaylistSpeed(transfers: Map<Long, BatchTransferProgress>) {
    val speed = transfers.values.sumOf { it.bytesPerSecond }
    if (speed > 0) {
        Text("Combined speed · ${transferSize(speed)}/s", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun JobSummary(job: BatchJobEntity, items: List<BatchJobItemEntity>, transfers: Map<Long, BatchTransferProgress>) {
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
            PlaylistSpeed(transfers)
            if (awaitingSelection > 0) {
                Text("$awaitingSelection track(s) need a YouTube match. Open the track in the playlist to choose one.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            androidx.compose.material3.LinearProgressIndicator(
                progress = { if (total == 0) 0f else (completed + failed + items.count { it.status == BatchJobItemStatus.SKIPPED || it.status == BatchJobItemStatus.CANCELLED }).toFloat() / total },
                modifier = Modifier.fillMaxWidth(),
            )
            val format = when {
                job.formatPreference.startsWith("source:") -> audioFormatName(job.formatPreference.substringAfter(':'))
                job.formatPreference.startsWith("prefer:") -> audioFormatName(job.formatPreference.substringAfter(':')) + " or best audio"
                job.formatPreference == "audio_best" -> "Best available audio"
                else -> job.formatPreference
            }
            Text("Parallel downloads: ${job.concurrencyLimit} • Format: $format", style = MaterialTheme.typography.labelSmall)
            job.lastError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
internal fun JobActions(
    job: BatchJobEntity,
    items: List<BatchJobItemEntity>,
    viewModel: DynamicPlaylistViewModel,
    isSyncing: Boolean,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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

internal fun BatchJobStatus.displayName(): String = when (this) {
    BatchJobStatus.QUEUED -> "Queued"
    BatchJobStatus.RUNNING -> "Downloading"
    BatchJobStatus.PAUSED_RATE_LIMITED -> "Paused by provider rate limit"
    BatchJobStatus.COMPLETED -> "Completed"
    BatchJobStatus.COMPLETED_WITH_ERRORS -> "Completed with issues"
    BatchJobStatus.FAILED -> "Failed"
    BatchJobStatus.CANCELLED -> "Cancelled"
}

internal fun BatchJobItemStatus.displayName(): String = when (this) {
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
