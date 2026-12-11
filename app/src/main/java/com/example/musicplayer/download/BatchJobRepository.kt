package com.example.musicplayer.download

// Context: Coordinates durable job creation, scheduling and state transitions.

import android.content.Context
import android.os.Environment
import androidx.room.withTransaction
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkInfo
import androidx.work.workDataOf
import com.example.musicplayer.data.local.AppDatabase
import com.example.musicplayer.data.local.entity.BatchJobEntity
import com.example.musicplayer.data.local.entity.BatchJobItemEntity
import com.example.musicplayer.data.local.entity.BatchJobItemStatus
import com.example.musicplayer.data.local.entity.BatchJobKind
import com.example.musicplayer.data.local.entity.BatchJobStatus
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryState
import com.example.musicplayer.data.source.ManifestCompleteness
import com.example.musicplayer.data.source.MAX_REMOTE_PLAYLIST_TRACKS
import com.example.musicplayer.data.source.PlaylistManifest
import com.example.musicplayer.data.source.isImportable
import com.example.musicplayer.data.source.allowsDestructiveArchival
import com.example.musicplayer.data.youtube.YouTubeMatchSnapshotCodec
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Owns durable batch state and its unique WorkManager request.
 *
 * Room is committed before work is enqueued. [enqueuePendingJobs] repairs the small crash window
 * between those operations; WorkManager input contains only the stable job ID.
 */
data class DynamicPlaylistSyncCommit(
    val addedOccurrences: Int,
    val reactivatedOccurrences: Int,
    val archivedOccurrences: Int,
    val downloadJob: BatchJobEntity?,
    val archivalSkipped: Boolean = false,
)

class BatchJobRepository(
    private val context: Context,
    private val database: AppDatabase = AppDatabase.getInstance(context),
    private val workManager: WorkManager = WorkManager.getInstance(context),
) {
    private val matchCodec = YouTubeMatchSnapshotCodec()

    fun observeJobs(): Flow<List<BatchJobEntity>> = database.batchJobDao().observeJobs()

    fun observeItems(jobId: String): Flow<List<BatchJobItemEntity>> =
        database.batchJobDao().observeJobItems(jobId)

    fun observePlaylistItems(playlistId: Long): Flow<List<BatchJobItemEntity>> =
        database.batchJobDao().observePlaylistItemsNewestFirst(playlistId)

    internal fun observeTransfers(jobId: String): Flow<Map<Long, BatchTransferProgress>> =
        workManager.getWorkInfosForUniqueWorkFlow(uniqueWorkName(jobId))
            .map { work ->
                work.firstOrNull { it.state == WorkInfo.State.RUNNING }?.progress
                    ?.getLongArray(KEY_BATCH_TRANSFERS)?.decodeTransfers().orEmpty()
            }
            .distinctUntilChanged()

    suspend fun getJob(jobId: String): BatchJobEntity? =
        database.batchJobDao().getJob(jobId)

    suspend fun getJobItems(jobId: String): List<BatchJobItemEntity> =
        database.batchJobDao().getJobItems(jobId)

    /** Imports available valid occurrences; partial snapshots never authorize destructive sync. */
    suspend fun createJob(
        manifest: PlaylistManifest,
        kind: BatchJobKind = BatchJobKind.INITIAL_IMPORT,
        concurrencyLimit: Int = DEFAULT_CONCURRENCY,
        maxItemAttempts: Int = DEFAULT_MAX_ATTEMPTS,
        formatPreference: String = DEFAULT_FORMAT_PREFERENCE,
        entryIds: Set<Long>? = null,
    ): BatchJobEntity = withContext(Dispatchers.IO) {
        require(manifest.isImportable) { "The playlist contains no downloadable tracks." }
        require(
            manifest.metadata.title.isNotBlank() &&
                manifest.identity.playlistId.isNotBlank() &&
                manifest.identity.canonicalUrl.isNotBlank()
        ) {
            "Playlist identity and title must not be blank."
        }
        require(manifest.observedTrackCount >= manifest.tracks.size) {
            "The observed count cannot be smaller than the valid occurrence list."
        }
        if (manifest.completeness == ManifestCompleteness.COMPLETE) {
            require(manifest.paginationComplete && manifest.incompleteReason == null &&
                manifest.observedTrackCount == manifest.tracks.size &&
                (manifest.declaredTrackCount == null || manifest.declaredTrackCount == manifest.tracks.size)
            ) { "A complete manifest contains inconsistent completeness metadata." }
        }
        require(manifest.tracks.all { it.occurrenceKey.isNotBlank() && it.title.isNotBlank() } &&
            manifest.tracks.map { it.occurrenceKey }.distinct().size == manifest.tracks.size
        ) { "The manifest contains blank or duplicate occurrence identities." }
        require(manifest.tracks.all { track ->
            when (manifest.identity.provider) {
                com.example.musicplayer.data.source.SourceProvider.YOUTUBE,
                com.example.musicplayer.data.source.SourceProvider.YOUTUBE_MUSIC ->
                    !track.canonicalTrackUrl.isNullOrBlank()
                com.example.musicplayer.data.source.SourceProvider.SPOTIFY ->
                    !track.providerTrackId.isNullOrBlank() || !track.canonicalTrackUrl.isNullOrBlank()
            }
        }) { "One or more source tracks do not contain a stable provider identity." }
        require(manifest.tracks.map { it.sourcePosition } == manifest.tracks.indices.toList()) {
            "Manifest source positions must be a complete zero-based ordering."
        }
        require(entryIds == null || entryIds.isNotEmpty()) { "A batch job must contain at least one selected occurrence." }
        require(concurrencyLimit in 1..5) { "Concurrency must be between 1 and 5." }
        require(maxItemAttempts in 1..10) { "Maximum item attempts must be between 1 and 10." }
        require(formatPreference.isNotBlank()) { "Format preference must not be blank." }

        val importTracks = manifest.tracks.take(MAX_REMOTE_PLAYLIST_TRACKS)
        val now = System.currentTimeMillis()
        var restartedExistingJob = false
        val playlistDao = database.dynamicPlaylistDao()
        val job = database.withTransaction {
            val existing = playlistDao.findBySource(
                manifest.identity.provider,
                manifest.identity.playlistId,
            )
            val playlist = if (existing == null) {
                val root = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                    "${MediaDownloadWorker.APP_SUBFOLDER}/DynamicPlaylists",
                )
                val suffix = UUID.nameUUIDFromBytes(
                    "${manifest.identity.provider}:${manifest.identity.playlistId}"
                        .toByteArray(StandardCharsets.UTF_8),
                ).toString().take(8)
                val directory = DownloadFilePublisher.resolveTargetDirectory(
                    root,
                    "${manifest.metadata.title}-$suffix",
                )
                val id = playlistDao.insertPlaylist(
                    DynamicPlaylistEntity(
                        provider = manifest.identity.provider,
                        remotePlaylistId = manifest.identity.playlistId,
                        canonicalUrl = manifest.identity.canonicalUrl,
                        displayName = manifest.metadata.title,
                        directoryPath = directory.canonicalPath,
                        orderedEnabled = true,
                        dynamicSyncEnabled = false,
                        createdAt = now,
                        updatedAt = now,
                        lastSuccessfulSyncAt = null,
                    ),
                )
                playlistDao.getPlaylist(id)
                    ?: error("New dynamic playlist could not be read back.")
            } else {
                val updated = existing.copy(
                    canonicalUrl = manifest.identity.canonicalUrl,
                    displayName = manifest.metadata.title,
                    updatedAt = now,
                )
                playlistDao.updatePlaylist(updated)
                updated
            }

            // Do not mutate a manifest underneath a running job: its item set was snapshotted
            // in the same transaction as job creation and must remain stable for this execution.
            val activeJob = database.batchJobDao().findActiveJob(playlist.playlistId)
            if (activeJob != null) {
                val activeEntryIds = database.batchJobDao().getJobItems(activeJob.jobId)
                    .map { it.entryId }.toSet()
                if (entryIds != null) {
                    require(entryIds.all { it in activeEntryIds }) {
                        "Another job is already active for this playlist and does not contain all requested occurrences."
                    }
                } else {
                    val existingIdsByKey = playlistDao.getEntriesIncludingArchived(playlist.playlistId)
                        .associate { it.occurrenceKey to it.entryId }
                    require(importTracks.all { track ->
                        existingIdsByKey[track.occurrenceKey]?.let(activeEntryIds::contains) == true
                    }) {
                        "A batch job is already active. Wait for it to finish before adding new occurrences."
                    }
                }
                return@withTransaction activeJob
            }

            val previousEntries = playlistDao.getEntriesIncludingArchived(playlist.playlistId)
                .associateBy { it.occurrenceKey }
            var nextCustomPosition = (previousEntries.values.maxOfOrNull { it.customPosition } ?: -1) + 1
            importTracks.forEach { track ->
                val previous = previousEntries[track.occurrenceKey]
                if (previous == null) {
                    playlistDao.insertEntry(
                        DynamicPlaylistEntryEntity(
                            playlistId = playlist.playlistId,
                            occurrenceKey = track.occurrenceKey,
                            providerTrackId = track.providerTrackId,
                            duplicateOrdinal = duplicateOrdinal(track.occurrenceKey),
                            sourcePosition = track.sourcePosition,
                            customPosition = if (previousEntries.isEmpty()) track.sourcePosition else nextCustomPosition++,
                            title = track.title,
                            creator = track.creator,
                            durationMs = track.durationMs,
                            canonicalTrackUrl = track.canonicalTrackUrl,
                            matchSnapshotJson = null,
                            mediaId = null,
                            state = DynamicPlaylistEntryState.ACTIVE,
                            archivedAt = null,
                            lastSeenInRemoteAt = now,
                        ),
                    )
                } else {
                    playlistDao.updateEntry(
                        previous.copy(
                            providerTrackId = track.providerTrackId,
                            sourcePosition = track.sourcePosition,
                            title = track.title,
                            creator = track.creator,
                            durationMs = track.durationMs,
                            canonicalTrackUrl = track.canonicalTrackUrl,
                            state = DynamicPlaylistEntryState.ACTIVE,
                            archivedAt = null,
                            lastSeenInRemoteAt = now,
                        ),
                    )
                }
            }

            val activeEntries = playlistDao.getActiveEntries(playlist.playlistId)
            if (entryIds != null) {
                require(activeEntries.count { it.entryId in entryIds } == entryIds.size) {
                    "One or more selected occurrences do not belong to this playlist."
                }
            }
            val entriesToQueue = activeEntries.filter { entryIds == null || it.entryId in entryIds }
                .filter { entry ->
                    if (entryIds != null) {
                        true
                    } else {
                        val mediaIsValid = isMediaStillValid(entry.mediaId)
                        if (!mediaIsValid && entry.mediaId != null) {
                            playlistDao.updateEntry(entry.copy(mediaId = null))
                        }
                        !mediaIsValid
                    }
                }
            val latestJob = database.batchJobDao().findLatestJob(playlist.playlistId, kind)
            val requestedEntryIds = entryIds ?: activeEntries.map { it.entryId }.toSet()
            val latestEntryIds = latestJob?.let {
                database.batchJobDao().getJobItems(it.jobId).map { item -> item.entryId }.toSet()
            }

            if (entriesToQueue.isEmpty()) {
                if (latestJob != null && latestEntryIds == requestedEntryIds) {
                    latestJob
                } else {
                    val completedNoOp = BatchJobEntity(
                        jobId = UUID.randomUUID().toString(),
                        dynamicPlaylistId = playlist.playlistId,
                        kind = kind,
                        status = BatchJobStatus.COMPLETED,
                        concurrencyLimit = concurrencyLimit,
                        maxItemAttempts = maxItemAttempts,
                        formatPreference = formatPreference,
                        createdAt = now,
                        updatedAt = now,
                        lastError = null,
                    )
                    database.batchJobDao().insertJob(completedNoOp)
                    completedNoOp
                }
            } else if (latestJob != null && latestEntryIds == requestedEntryIds &&
                latestJob.status in setOf(BatchJobStatus.FAILED, BatchJobStatus.COMPLETED_WITH_ERRORS) &&
                latestJob.formatPreference == formatPreference && latestJob.concurrencyLimit == concurrencyLimit &&
                latestJob.maxItemAttempts == maxItemAttempts &&
                entryIds == null
            ) {
                database.batchJobDao().resetItemsForRetry(
                    latestJob.jobId,
                    entriesToQueue.map { it.entryId },
                )
                database.batchJobDao().updateJobStatus(
                    latestJob.jobId, BatchJobStatus.QUEUED, now, null,
                )
                restartedExistingJob = true
                latestJob.copy(status = BatchJobStatus.QUEUED, updatedAt = now, lastError = null)
            } else {
                val jobId = UUID.randomUUID().toString()
                val newJob = BatchJobEntity(
                    jobId = jobId,
                    dynamicPlaylistId = playlist.playlistId,
                    kind = kind,
                    status = BatchJobStatus.QUEUED,
                    concurrencyLimit = concurrencyLimit,
                    maxItemAttempts = maxItemAttempts,
                    formatPreference = formatPreference,
                    createdAt = now,
                    updatedAt = now,
                    lastError = null,
                )
                val items = entriesToQueue.map { entry ->
                    BatchJobItemEntity(
                        jobId = jobId,
                        entryId = entry.entryId,
                        status = BatchJobItemStatus.PENDING,
                        attemptCount = 0,
                        lastErrorCode = null,
                        lastErrorMessage = null,
                        nextRetryAt = null,
                        selectedVideoId = null,
                        selectedVideoCanonicalUrl = null,
                        formatPreference = null,
                        outputMediaId = null,
                        outputPath = null,
                    )
                }
                check(database.batchJobDao().createJobWithItems(newJob, items)) {
                    "Batch job could not be created; playlist occurrence ownership was invalid."
                }
                newJob
            }
        }

        if (job.status == BatchJobStatus.QUEUED ||
            job.status == BatchJobStatus.RUNNING ||
            job.status == BatchJobStatus.PAUSED_RATE_LIMITED
        ) {
            enqueue(
                job.jobId,
                if (restartedExistingJob) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            )
        }
        return@withContext job
    }

    /**
     * Reconciles a fully validated remote manifest and creates any required additions job
     * in the same Room transaction. The caller enqueues the committed job after this returns.
     */
    suspend fun reconcileSyncManifest(
        playlistId: Long,
        manifest: PlaylistManifest,
    ): DynamicPlaylistSyncCommit = withContext(Dispatchers.IO) {
        validateSyncManifest(manifest)
        val now = System.currentTimeMillis()
        val commit = database.withTransaction {
            val playlistDao = database.dynamicPlaylistDao()
            val playlist = playlistDao.getPlaylist(playlistId)
                ?: throw IllegalArgumentException("Remote playlist no longer exists.")
            require(playlist.dynamicSyncEnabled) { "Enable Dynamic Sync before syncing this playlist." }
            require(playlist.provider == manifest.identity.provider &&
                playlist.remotePlaylistId == manifest.identity.playlistId
            ) { "The fetched manifest belongs to a different remote playlist." }
            require(database.batchJobDao().findActiveJob(playlistId) == null) {
                "Wait for the current download job to finish before syncing."
            }

            val previous = playlistDao.getEntriesIncludingArchived(playlistId).associateBy { it.occurrenceKey }
            val syncTracks = manifest.tracks.take(MAX_REMOTE_PLAYLIST_TRACKS)
            val incomingKeys = syncTracks.map { it.occurrenceKey }.toSet()
            val archivalAllowed = manifest.allowsDestructiveArchival
            val removed = if (archivalAllowed) previous.values.filter {
                it.state == DynamicPlaylistEntryState.ACTIVE && it.occurrenceKey !in incomingKeys
            } else emptyList()
            removed.forEach { old ->
                playlistDao.updateEntry(old.copy(state = DynamicPlaylistEntryState.ARCHIVED, archivedAt = now))
            }
            var nextCustomPosition = (previous.values.maxOfOrNull { it.customPosition } ?: -1) + 1
            val occupiedCustomPositions = previous.values
                .filter { it.state == DynamicPlaylistEntryState.ACTIVE && it.occurrenceKey in incomingKeys }
                .map { it.customPosition }
                .toMutableSet()
            var added = 0
            var reactivated = 0

            syncTracks.forEach { track ->
                val old = previous[track.occurrenceKey]
                if (old == null) {
                    while (nextCustomPosition in occupiedCustomPositions) nextCustomPosition++
                    val customPosition = nextCustomPosition++
                    occupiedCustomPositions += customPosition
                    val id = playlistDao.insertEntry(
                        DynamicPlaylistEntryEntity(
                            playlistId = playlistId,
                            occurrenceKey = track.occurrenceKey,
                            providerTrackId = track.providerTrackId,
                            duplicateOrdinal = duplicateOrdinal(track.occurrenceKey),
                            sourcePosition = track.sourcePosition,
                            customPosition = customPosition,
                            title = track.title,
                            creator = track.creator,
                            durationMs = track.durationMs,
                            canonicalTrackUrl = track.canonicalTrackUrl,
                            matchSnapshotJson = null,
                            mediaId = null,
                            state = DynamicPlaylistEntryState.ACTIVE,
                            archivedAt = null,
                            lastSeenInRemoteAt = now,
                        ),
                    )
                    added++
                } else {
                    val wasArchived = old.state == DynamicPlaylistEntryState.ARCHIVED
                    val restoredCustomPosition = if (wasArchived && old.customPosition in occupiedCustomPositions) {
                        while (nextCustomPosition in occupiedCustomPositions) nextCustomPosition++
                        nextCustomPosition++
                    } else {
                        old.customPosition
                    }
                    if (wasArchived) occupiedCustomPositions += restoredCustomPosition
                    playlistDao.updateEntry(
                        old.copy(
                            providerTrackId = track.providerTrackId,
                            sourcePosition = track.sourcePosition,
                            customPosition = restoredCustomPosition,
                            title = track.title,
                            creator = track.creator,
                            durationMs = track.durationMs,
                            canonicalTrackUrl = track.canonicalTrackUrl,
                            state = DynamicPlaylistEntryState.ACTIVE,
                            archivedAt = null,
                            lastSeenInRemoteAt = now,
                        ),
                    )
                    if (wasArchived) reactivated++
                }
            }

            playlistDao.updatePlaylist(
                playlist.copy(
                    canonicalUrl = manifest.identity.canonicalUrl,
                    displayName = manifest.metadata.title,
                    updatedAt = now,
                    lastSuccessfulSyncAt = if (archivalAllowed) now else playlist.lastSuccessfulSyncAt,
                ),
            )

            DynamicPlaylistSyncCommit(
                addedOccurrences = added,
                reactivatedOccurrences = reactivated,
                archivedOccurrences = removed.size,
                downloadJob = createMissingJob(playlistId)?.first,
                archivalSkipped = !archivalAllowed,
            )
        }

        return@withContext commit
    }

    /** Queues current missing files without syncing or restarting already playable items. */
    suspend fun queueMissingDownloads(playlistId: Long, entryId: Long? = null, failedOnly: Boolean = false): Int = withContext(Dispatchers.IO) {
        val (job, count) = database.withTransaction {
            val playlist = database.dynamicPlaylistDao().getPlaylist(playlistId)
                ?: throw IllegalArgumentException("Remote playlist no longer exists.")
            val folder = File(playlist.directoryPath)
            require(folder.isDirectory && folder.canWrite()) {
                "The playlist folder is unavailable. Restore it before downloading."
            }
            checkNoOtherActiveJob(playlistId)
            createMissingJob(playlistId, entryId, failedOnly)
        } ?: return@withContext 0
        enqueueCommittedJob(job.jobId)
        count
    }

    /** Called inside the transaction that checks for competing work. */
    private suspend fun createMissingJob(
        playlistId: Long,
        entryId: Long? = null,
        failedOnly: Boolean = false,
    ): Pair<BatchJobEntity, Int>? {
        val playlists = database.dynamicPlaylistDao()
        val jobs = database.batchJobDao()
        val latestItems = jobs.getPlaylistItemsNewestFirst(playlistId).distinctBy { it.entryId }
            .associateBy { it.entryId }
        val missing = playlists.getActiveEntries(playlistId).filter { entry ->
            val itemStatus = latestItems[entry.entryId]?.status
            (entryId == null || entry.entryId == entryId) &&
                (!failedOnly || itemStatus == BatchJobItemStatus.FAILED) &&
                itemStatus != BatchJobItemStatus.AWAITING_SELECTION &&
                !isMediaStillValid(entry.mediaId)
        }.take(MAX_REMOTE_PLAYLIST_TRACKS)
        if (missing.isEmpty()) return null

        val original = jobs.findLatestJob(playlistId, BatchJobKind.INITIAL_IMPORT)
        val now = System.currentTimeMillis()
        val job = BatchJobEntity(
            jobId = UUID.randomUUID().toString(),
            dynamicPlaylistId = playlistId,
            kind = BatchJobKind.SYNC_ADDITIONS,
            status = BatchJobStatus.QUEUED,
            concurrencyLimit = original?.concurrencyLimit ?: DEFAULT_CONCURRENCY,
            maxItemAttempts = original?.maxItemAttempts ?: DEFAULT_MAX_ATTEMPTS,
            formatPreference = original?.formatPreference ?: DEFAULT_FORMAT_PREFERENCE,
            createdAt = now,
            updatedAt = now,
            lastError = null,
        )
        val items = missing.map { entry ->
            if (entry.mediaId != null) playlists.updateEntry(entry.copy(mediaId = null))
            val previous = latestItems[entry.entryId]
            BatchJobItemEntity(
                jobId = job.jobId,
                entryId = entry.entryId,
                status = BatchJobItemStatus.PENDING,
                attemptCount = 0,
                lastErrorCode = null,
                lastErrorMessage = null,
                nextRetryAt = null,
                selectedVideoId = previous?.selectedVideoId,
                selectedVideoCanonicalUrl = previous?.selectedVideoCanonicalUrl,
                formatPreference = previous?.formatPreference,
                outputMediaId = null,
                outputPath = null,
            )
        }
        check(jobs.createJobWithItems(job, items)) { "Missing tracks could not be committed to the download queue." }
        return job to items.size
    }

    private suspend fun checkNoOtherActiveJob(playlistId: Long, currentJobId: String? = null) {
        val active = database.batchJobDao().findActiveJob(playlistId)
        require(active == null || active.jobId == currentJobId) {
            "Wait for the current download job to finish before starting another."
        }
    }

    suspend fun enqueueCommittedJob(jobId: String) {
        val job = database.batchJobDao().getJob(jobId)
            ?: throw IllegalArgumentException("Committed batch job does not exist.")
        require(job.status == BatchJobStatus.QUEUED) { "Only a queued batch job can be enqueued." }
        enqueue(jobId)
    }

    private suspend fun isMediaStillValid(mediaId: Long?): Boolean {
        if (mediaId == null) return false
        val media = database.mediaDao().findById(mediaId) ?: return false
        return BatchAudioFile.hasAudio(File(media.filePath))
    }

    private fun validateSyncManifest(manifest: PlaylistManifest) {
        require(manifest.isImportable) {
            "The provider returned no usable tracks; no local changes were made."
        }
        require(manifest.metadata.title.isNotBlank() &&
            manifest.identity.playlistId.isNotBlank() && manifest.identity.canonicalUrl.isNotBlank()
        ) { "Playlist identity and title must not be blank." }
        require(manifest.tracks.isNotEmpty()) { "The provider returned an empty playlist; no local changes were made." }
        require(manifest.observedTrackCount >= manifest.tracks.size) {
            "The observed count cannot be smaller than the valid occurrence list."
        }
        if (manifest.allowsDestructiveArchival) {
            require(manifest.observedTrackCount == manifest.tracks.size &&
                (manifest.declaredTrackCount == null || manifest.declaredTrackCount == manifest.tracks.size)
            ) { "The complete manifest count is inconsistent; no local changes were made." }
        }
        require(manifest.tracks.map { it.sourcePosition } == manifest.tracks.indices.toList()) {
            "Manifest source positions are not a complete ordering."
        }
        require(manifest.tracks.all { it.occurrenceKey.isNotBlank() && it.title.isNotBlank() } &&
            manifest.tracks.map { it.occurrenceKey }.distinct().size == manifest.tracks.size
        ) { "The manifest contains invalid or duplicate occurrence identities." }
        require(manifest.tracks.all { track ->
            when (manifest.identity.provider) {
                com.example.musicplayer.data.source.SourceProvider.YOUTUBE,
                com.example.musicplayer.data.source.SourceProvider.YOUTUBE_MUSIC ->
                    !track.canonicalTrackUrl.isNullOrBlank()
                com.example.musicplayer.data.source.SourceProvider.SPOTIFY ->
                    !track.providerTrackId.isNullOrBlank() || !track.canonicalTrackUrl.isNullOrBlank()
            }
        }) { "One or more tracks do not contain a stable provider identity." }
    }

    /** Explicitly chooses one of the candidates saved for a Spotify occurrence. */
    suspend fun selectCandidate(jobId: String, entryId: Long, candidateId: String) {
        val needsNewWork = database.withTransaction {
            val parent = database.batchJobDao().getJob(jobId)
                ?: throw IllegalArgumentException("Batch job does not exist.")
            checkNoOtherActiveJob(parent.dynamicPlaylistId, jobId)
            val entry = database.dynamicPlaylistDao().getEntry(entryId)
                ?: throw IllegalArgumentException("Playlist occurrence does not exist.")
            require(entry.state == DynamicPlaylistEntryState.ACTIVE) { "This track is archived." }
            val item = database.batchJobDao().getJobItem(jobId, entryId)
                ?: throw IllegalArgumentException("Batch job does not contain this occurrence.")
            val snapshotJson = entry.matchSnapshotJson
                ?: throw IllegalStateException("No candidate results are available for this occurrence.")
            val snapshot = matchCodec.decode(snapshotJson).selectCandidate(candidateId)
            val selected = snapshot.candidates.first { it.candidateId == candidateId }
            database.dynamicPlaylistDao().updateEntry(entry.copy(matchSnapshotJson = matchCodec.encode(snapshot)))
            require(item.status == BatchJobItemStatus.AWAITING_SELECTION) {
                "This occurrence is not waiting for a candidate selection."
            }
            database.batchJobDao().setItemSelection(
                item.itemId,
                selected.video.videoId,
                selected.video.url,
                BatchJobItemStatus.QUEUED,
            )
            val jobWasActive = database.batchJobDao().findActiveJob(parent.dynamicPlaylistId) != null
            if (!jobWasActive) {
                database.batchJobDao().updateJobStatus(jobId, BatchJobStatus.QUEUED, System.currentTimeMillis(), null)
            }
            !jobWasActive
        }
        enqueue(jobId, if (needsNewWork) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP)
    }

    /** Retries only one failed item; successful siblings and their output files remain untouched. */
    suspend fun retryItem(jobId: String, entryId: Long) {
        database.withTransaction {
            val parent = database.batchJobDao().getJob(jobId)
                ?: throw IllegalArgumentException("Batch job does not exist.")
            checkNoOtherActiveJob(parent.dynamicPlaylistId)
            require(parent.status == BatchJobStatus.COMPLETED_WITH_ERRORS ||
                parent.status == BatchJobStatus.FAILED
            ) { "Finish or pause the current job before manually retrying an item." }
            val item = database.batchJobDao().getJobItem(jobId, entryId)
                ?: throw IllegalArgumentException("Batch job item does not exist.")
            require(item.status == BatchJobItemStatus.FAILED) {
                "Only a failed item can be manually retried."
            }
            database.batchJobDao().updateItemProgress(
                item.itemId,
                BatchJobItemStatus.QUEUED,
                0,
                null,
                null,
                null,
            )
            database.batchJobDao().updateJobStatus(
                jobId,
                BatchJobStatus.QUEUED,
                System.currentTimeMillis(),
                null,
            )
        }
        enqueue(jobId, ExistingWorkPolicy.REPLACE)
    }

    /** Retries only FAILED items, preserving successful outputs and items awaiting manual selection. */
    suspend fun retryFailedItems(jobId: String): Int {
        val resetCount = database.withTransaction {
            val job = database.batchJobDao().getJob(jobId)
                ?: throw IllegalArgumentException("Batch job does not exist.")
            checkNoOtherActiveJob(job.dynamicPlaylistId)
            require(job.status == BatchJobStatus.FAILED ||
                job.status == BatchJobStatus.COMPLETED_WITH_ERRORS
            ) { "Only a finished job with errors can retry failed items." }
            val count = database.batchJobDao().resetFailedItemsForRetry(jobId)
            require(count > 0) { "This job has no failed items to retry." }
            database.batchJobDao().updateJobStatus(
                jobId, BatchJobStatus.QUEUED, System.currentTimeMillis(), null,
            )
            count
        }
        enqueue(jobId, ExistingWorkPolicy.REPLACE)
        return resetCount
    }

    /** Restarts unfinished/failed work after a job-level failure; successful outputs are preserved. */
    suspend fun restartJob(jobId: String) {
        database.withTransaction {
            val job = database.batchJobDao().getJob(jobId)
                ?: throw IllegalArgumentException("Batch job does not exist.")
            checkNoOtherActiveJob(job.dynamicPlaylistId)
            require(job.status == BatchJobStatus.FAILED ||
                job.status == BatchJobStatus.COMPLETED_WITH_ERRORS
            ) { "Only a failed or completed-with-errors job can be restarted." }
            database.batchJobDao().resetItemsForJobRestart(jobId)
            database.batchJobDao().updateJobStatus(
                jobId, BatchJobStatus.QUEUED, System.currentTimeMillis(), null,
            )
        }
        enqueue(jobId, ExistingWorkPolicy.REPLACE)
    }

    /** Allows an immediate wake-up after the provider and item cooldowns have elapsed. */
    suspend fun resumePausedJob(jobId: String): Unit = withContext(Dispatchers.IO) {
        database.withTransaction {
            val job = database.batchJobDao().getJob(jobId)
                ?: throw IllegalArgumentException("Batch job does not exist.")
            require(job.status == BatchJobStatus.PAUSED_RATE_LIMITED) {
                "Only a rate-limited batch job can be resumed."
            }
            val now = System.currentTimeMillis()
            require(BatchProviderExtractionGate.remainingCooldownMillis(context) == 0L &&
                database.batchJobDao().getJobItems(jobId).none {
                    it.status == BatchJobItemStatus.RETRY_WAIT && it.lastErrorCode == "RATE_LIMITED" &&
                        (it.nextRetryAt ?: 0L) > now
                }
            ) { "The provider cooldown is still active. Downloads will resume automatically." }
            database.batchJobDao().resumeRateLimitedItems(jobId)
            database.batchJobDao().updateJobStatus(
                jobId, BatchJobStatus.QUEUED, now, null,
            )
        }
        enqueue(jobId, ExistingWorkPolicy.REPLACE)
    }

    suspend fun cancelJob(jobId: String) {
        val current = database.batchJobDao().getJob(jobId)
            ?: throw IllegalArgumentException("Batch job does not exist.")
        if (current.status == BatchJobStatus.CANCELLED) return
        require(current.status != BatchJobStatus.COMPLETED &&
            current.status != BatchJobStatus.COMPLETED_WITH_ERRORS &&
            current.status != BatchJobStatus.FAILED
        ) { "A finished batch job cannot be cancelled." }

        // Commit cancellation before signalling WorkManager. The DAO rechecks the
        // current state in the same transaction, so a just-completed job stays completed.
        val cancelled = database.batchJobDao().cancelJobIfActive(jobId, System.currentTimeMillis())
        val latest = database.batchJobDao().getJob(jobId)
        if (cancelled || latest == null || latest.status == BatchJobStatus.CANCELLED) {
            workManager.cancelUniqueWork(uniqueWorkName(jobId))
        }
    }

    /** Re-enqueues jobs committed to Room before a process crash interrupted WorkManager enqueue. */
    suspend fun enqueuePendingJobs() {
        database.batchJobDao().getJobsInStates(
            listOf(BatchJobStatus.QUEUED, BatchJobStatus.RUNNING, BatchJobStatus.PAUSED_RATE_LIMITED),
        ).forEach { enqueue(it.jobId) }
    }

    private fun enqueue(
        jobId: String,
        policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP,
    ) {
        val request = OneTimeWorkRequestBuilder<PlaylistBatchWorker>()
            .setInputData(workDataOf(PlaylistBatchWorker.KEY_JOB_ID to jobId))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.LINEAR, WORK_RETRY_SECONDS, TimeUnit.SECONDS)
            .addTag(PlaylistBatchWorker.WORK_TAG)
            .build()
        workManager.enqueueUniqueWork(uniqueWorkName(jobId), policy, request)
    }

    private fun uniqueWorkName(jobId: String) = "dynamic-playlist-batch-$jobId"

    private fun duplicateOrdinal(occurrenceKey: String): Int =
        occurrenceKey.substringAfterLast(':').toIntOrNull()?.coerceAtLeast(0) ?: 0

    companion object {
        const val DEFAULT_CONCURRENCY = 2
        const val DEFAULT_MAX_ATTEMPTS = 3
        const val DEFAULT_FORMAT_PREFERENCE = "audio_best"
        private const val WORK_RETRY_SECONDS = 10L
    }
}


/** A persisted media row is usable only while its backing file is readable and non-empty. */
internal fun isReadableNonEmptyMediaFile(path: String?): Boolean {
    if (path.isNullOrBlank()) return false
    val file = File(path)
    return file.isFile && file.canRead() && file.length() > 0L
}
