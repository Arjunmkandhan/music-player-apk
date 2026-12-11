package com.example.musicplayer.download

// Context: WorkManager execution for durable batch transfers and recovery.

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.room.withTransaction
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.musicplayer.R
import com.example.musicplayer.data.local.AppDatabase
import com.example.musicplayer.data.local.StorageScanner
import com.example.musicplayer.data.local.entity.BatchJobEntity
import com.example.musicplayer.data.local.entity.BatchJobItemEntity
import com.example.musicplayer.data.local.entity.BatchJobItemStatus
import com.example.musicplayer.data.local.entity.BatchJobStatus
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryState
import com.example.musicplayer.data.source.SourceProvider
import com.example.musicplayer.data.youtube.OkHttpDownloader
import com.example.musicplayer.data.youtube.StreamKind
import com.example.musicplayer.data.youtube.YouTubeMatchSnapshotCodec
import com.example.musicplayer.data.youtube.YouTubeRateLimitException
import com.example.musicplayer.data.youtube.YouTubeTrackMatchInput
import com.example.musicplayer.data.youtube.YouTubeTrackMatcher
import com.example.musicplayer.data.youtube.YouTubeRepository
import com.example.musicplayer.data.youtube.YouTubeStreamOption
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

/**
 * NewPipe's extractor is process-global. Share one extraction mutex and short-lived provider
 * cooldown across all playlist workers so concurrent jobs do not amplify a 429/Recaptcha response.
 */
internal object BatchProviderExtractionGate {
    val mutex = Mutex()

    @Volatile
    private var cooldownUntilMillis: Long = 0L

    @Synchronized
    fun remainingCooldownMillis(context: Context): Long {
        val persistedUntil = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_COOLDOWN_UNTIL, 0L)
        cooldownUntilMillis = maxOf(cooldownUntilMillis, persistedUntil)
        return (cooldownUntilMillis - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    @Synchronized
    fun pauseFor(context: Context, durationMillis: Long) {
        val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        val persistedUntil = preferences.getLong(KEY_COOLDOWN_UNTIL, 0L)
        cooldownUntilMillis = maxOf(
            cooldownUntilMillis,
            persistedUntil,
            System.currentTimeMillis() + durationMillis.coerceAtLeast(1_000L),
        )
        // The timestamp is a global provider cooldown, not job state or a secret.
        preferences.edit().putLong(KEY_COOLDOWN_UNTIL, cooldownUntilMillis).commit()
    }

    private const val PREFERENCES_NAME = "batch_provider_state"
    private const val KEY_COOLDOWN_UNTIL = "provider_cooldown_until"
}

/**
 * One durable worker per playlist job. Room owns item state; this worker only receives a job ID.
 * NewPipe extraction is serialized while byte transfers are bounded by the job's concurrency limit.
 */
class PlaylistBatchWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    private val database by lazy { AppDatabase.getInstance(applicationContext) }
    private val youtube by lazy { YouTubeRepository() }
    private val matcher by lazy { YouTubeTrackMatcher.using(youtube) }
    private val snapshotCodec by lazy { YouTubeMatchSnapshotCodec() }
    private val extractionMutex = BatchProviderExtractionGate.mutex
    private val notificationMutex = Mutex()
    // Serialized with aggregate updates since setProgress replaces the whole payload.
    private val transfers = mutableMapOf<Long, BatchTransferProgress>()
    private var aggregate = AggregateProgress(0, 0, 0)

    private data class AggregateProgress(val percent: Int, val finished: Int, val total: Int)
    private val rateLimited = AtomicBoolean(false)
    @Volatile
    private var lastForegroundUpdateAtMillis: Long = 0L

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val jobId = inputData.getString(KEY_JOB_ID)?.takeIf(String::isNotBlank)
            ?: return@withContext Result.failure()
        val jobs = database.batchJobDao()
        val playlists = database.dynamicPlaylistDao()

        try {
            val job = jobs.getJob(jobId) ?: return@withContext Result.failure()
            if (job.status == BatchJobStatus.CANCELLED ||
                job.status == BatchJobStatus.COMPLETED ||
                job.status == BatchJobStatus.COMPLETED_WITH_ERRORS ||
                job.status == BatchJobStatus.FAILED
            ) {
                return@withContext Result.success()
            }

            jobs.recoverInterruptedItems(jobId)
            jobs.recoverInterruptedMatches(jobId)
            val now = System.currentTimeMillis()
            val waitingItems = jobs.getJobItems(jobId).filter { it.status in pendingStatuses }
            val providerCoolingDown = BatchProviderExtractionGate.remainingCooldownMillis(applicationContext) > 0L
            if (waitingItems.isNotEmpty() && (providerCoolingDown || waitingItems.any { it.inRateLimitCooldown(now) })) {
                jobs.updateJobStatus(
                    jobId,
                    BatchJobStatus.PAUSED_RATE_LIMITED,
                    now,
                    "Waiting for the provider rate-limit cooldown to expire.",
                )
                return@withContext Result.retry()
            }
            val pending = waitingItems.filter { (it.nextRetryAt ?: 0) <= now }
            if (pending.isEmpty()) return@withContext finishPass(jobId)

            ensureNotificationChannel()
            setForeground(createForegroundInfo(jobId, job.status, 0))
            jobs.updateJobStatus(jobId, BatchJobStatus.RUNNING, now, null)

            val playlist = playlists.getPlaylist(job.dynamicPlaylistId)
                ?: throw IOException("The dynamic playlist no longer exists.")
            val configuredDirectory = File(playlist.directoryPath)
            val directory = configuredDirectory.canonicalFile
            val expectedRoot = File(
                android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_MUSIC),
                "${MediaDownloadWorker.APP_SUBFOLDER}/DynamicPlaylists",
            ).canonicalFile
            if (configuredDirectory.canonicalPath != playlist.directoryPath ||
                directory.parentFile != expectedRoot ||
                !directory.isDirectory ||
                !directory.canWrite()
            ) {
                throw IOException("The playlist download folder is missing, redirected, or not writable.")
            }
            DownloadFilePublisher.cleanupAbandonedTemporaryFiles(directory)

            val transferSlots = Semaphore(job.concurrencyLimit.coerceIn(1, 5))

            coroutineScope {
                pending.map { item ->
                    async {
                        transferSlots.withPermit {
                            if (rateLimited.get()) return@withPermit
                            processItem(job, item, directory)
                        }
                    }
                }.awaitAll()
            }

            finishPass(jobId)
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                database.withTransaction {
                    if (jobs.getJob(jobId)?.status in inProgressStatuses) {
                        jobs.recoverInterruptedItems(jobId)
                        jobs.recoverInterruptedMatches(jobId)
                        jobs.updateJobStatus(jobId, BatchJobStatus.QUEUED, System.currentTimeMillis(), null)
                    }
                }
            }
            throw cancelled
        } catch (error: Exception) {
            if (jobs.getJob(jobId)?.status == BatchJobStatus.CANCELLED) {
                return@withContext Result.success()
            }
            jobs.updateJobStatus(
                jobId,
                BatchJobStatus.FAILED,
                System.currentTimeMillis(),
                safeErrorMessage(error),
            )
            Result.failure()
        }
    }

    private suspend fun finishPass(jobId: String): Result = database.withTransaction {
        val jobs = database.batchJobDao()
        val job = jobs.getJob(jobId)
        if (job == null || job.status == BatchJobStatus.CANCELLED) return@withTransaction Result.success()

        val items = jobs.getJobItems(jobId)
        val now = System.currentTimeMillis()
        if (items.any { it.status in pendingStatuses || it.status == BatchJobItemStatus.MATCHING ||
                it.status == BatchJobItemStatus.DOWNLOADING }) {
            val paused = rateLimited.get() || items.any { it.inRateLimitCooldown(now) }
            jobs.updateJobStatus(
                jobId,
                if (paused) BatchJobStatus.PAUSED_RATE_LIMITED else BatchJobStatus.QUEUED,
                now,
                if (paused) "Waiting for the provider rate-limit cooldown to expire." else null,
            )
            Result.retry()
        } else {
            jobs.updateJobStatus(jobId, resolveBatchJobFinalStatus(items), now, null)
            Result.success()
        }
    }

    private suspend fun processItem(
        job: BatchJobEntity,
        originalItem: BatchJobItemEntity,
        directory: File,
    ) {
        val jobs = database.batchJobDao()
        val now = System.currentTimeMillis()
        if (jobs.claimItem(originalItem.itemId, now) != 1) return
        val item = jobs.getJobItem(job.jobId, originalItem.entryId) ?: return
        val entry = database.dynamicPlaylistDao().getEntry(item.entryId)
            ?: return failItem(item, "MISSING_ENTRY", "Playlist occurrence no longer exists.")
        val attempt = item.attemptCount
        if (entry.state == DynamicPlaylistEntryState.ARCHIVED) {
            jobs.updateItemProgress(item.itemId, BatchJobItemStatus.SKIPPED, attempt, null, null, null)
            return
        }

        try {
            ensureJobActive(job.jobId)
            // A previous process may have published the file and died before the Room transaction.
            val existingPath = item.outputPath?.let { File(it) }?.takeIf(BatchAudioFile::hasAudio)
                ?: entry.mediaId?.let { database.mediaDao().findById(it)?.filePath?.let { path -> File(path) } }
                    ?.takeIf(BatchAudioFile::hasAudio)
            if (existingPath != null) {
                BatchMediaRegistrationRepository(database, StorageScanner(applicationContext))
                    .registerPublishedOutput(job.jobId, job.dynamicPlaylistId, entry.entryId, existingPath)
                ensureJobActive(job.jobId)
                jobs.updateItemProgress(
                    item.itemId, BatchJobItemStatus.SUCCEEDED, attempt, null, null, null,
                )
                return
            }

            val sourceUrl = resolveVideoUrl(job, item, entry)
            if (sourceUrl == null) return

            val format = item.formatPreference ?: job.formatPreference
            val identity = "${job.dynamicPlaylistId}:${entry.providerTrackId ?: entry.canonicalTrackUrl ?: entry.occurrenceKey}"
            val report: suspend (BatchTransferPhase, Long, Long) -> Unit = { phase, bytes, total ->
                updateTransfer(item.itemId, BatchTransferProgress(attempt, phase, bytes, total))
            }
            val published = transferBatchStream(
                resolve = {
                    report(BatchTransferPhase.PREPARING, 0, 0)
                    val streams = extractionMutex.withLock {
                        ensureJobActive(job.jobId)
                        checkProviderCooldown()
                        youtube.getStreamOptions(sourceUrl, directFilesOnly = true).getOrElse { throw it }.streams
                    }
                    selectBatchStream(streams, format) ?: throw BatchFormatUnavailable()
                },
                transfer = { selected ->
                    ensureJobActive(job.jobId)
                    downloadAndPublish(directory, entry.title, identity, selected, "${job.jobId}-${item.itemId}", report)
                },
            )
            report(BatchTransferPhase.PROCESSING, 0, 0)
            ensureJobActive(job.jobId)
            BatchMediaRegistrationRepository(database, StorageScanner(applicationContext))
                .registerPublishedOutput(job.jobId, job.dynamicPlaylistId, entry.entryId, published)
            ensureJobActive(job.jobId)
            jobs.updateItemProgress(
                item.itemId, BatchJobItemStatus.SUCCEEDED, attempt, null, null, null,
            )
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { jobs.releaseItemAfterCancellation(item.itemId) }
            throw cancelled
        } catch (error: Exception) {
            val message = safeErrorMessage(error)
            if (isRateLimited(error)) {
                rateLimited.set(true)
                val providerRetryAfter = generateSequence<Throwable>(error) { it.cause }
                    .filterIsInstance<YouTubeRateLimitException>().firstOrNull()?.retryAfter
                val cooldownMs = ((error as? RateLimitedDownloadException)?.retryAfterMs
                    ?: RetryAfterParser.parseMillis(providerRetryAfter))
                    ?.coerceAtLeast(MIN_RATE_LIMIT_RETRY_MS) ?: RATE_LIMIT_RETRY_MS
                val alreadyPaused = (error as? RateLimitedDownloadException)?.alreadyPaused == true
                if (!alreadyPaused) BatchProviderExtractionGate.pauseFor(applicationContext, cooldownMs)
                if (!alreadyPaused && attempt >= job.maxItemAttempts) {
                    failItem(item, "ATTEMPTS_EXHAUSTED", message)
                } else {
                    jobs.updateItemProgress(
                        item.itemId,
                        BatchJobItemStatus.RETRY_WAIT,
                        if (alreadyPaused) (attempt - 1).coerceAtLeast(0) else attempt,
                        "RATE_LIMITED",
                        message,
                        System.currentTimeMillis() + cooldownMs,
                    )
                }
            } else if (isTransient(error) && attempt < job.maxItemAttempts) {
                jobs.updateItemProgress(
                    item.itemId,
                    BatchJobItemStatus.RETRY_WAIT,
                    attempt,
                    "TRANSIENT",
                    message,
                    System.currentTimeMillis() + retryDelay(attempt),
                )
            } else {
                val code = when {
                    isTransient(error) -> "ATTEMPTS_EXHAUSTED"
                    error is BatchFormatUnavailable -> "FORMAT_UNAVAILABLE"
                    error is BatchMediaUrlRejected || error is ContentNotAvailableException -> "MEDIA_UNAVAILABLE"
                    else -> "PERMANENT"
                }
                failItem(item, code, message)
            }
        } finally {
            if (currentCoroutineContext().isActive) {
                updateTransfer(item.itemId, null)
                updateAggregateProgress(job.jobId)
            }
        }
    }

    private suspend fun updateTransfer(itemId: Long, progress: BatchTransferProgress?) {
        notificationMutex.withLock {
            if (progress == null) {
                if (transfers.remove(itemId) == null) return
            } else if (transfers.put(itemId, progress) == progress) {
                return
            }
            publishWorkProgress()
        }
    }

    private suspend fun publishWorkProgress() {
        setProgress(workDataOf(
            KEY_PROGRESS to aggregate.percent,
            KEY_FINISHED to aggregate.finished,
            KEY_TOTAL to aggregate.total,
            KEY_BATCH_TRANSFERS to transfers.encodeTransfers(),
        ))
    }

    private suspend fun ensureJobActive(jobId: String) {
        currentCoroutineContext().ensureActive()
        val status = database.batchJobDao().getJob(jobId)?.status
        if (status == null || status == BatchJobStatus.CANCELLED) {
            throw CancellationException("Playlist batch job was cancelled or removed.")
        }
    }

    private suspend fun updateAggregateProgress(jobId: String) {
        notificationMutex.withLock {
            val items = database.batchJobDao().getJobItems(jobId)
            if (items.isEmpty()) return
            val finished = items.count {
                it.status == BatchJobItemStatus.SUCCEEDED ||
                    it.status == BatchJobItemStatus.FAILED ||
                    it.status == BatchJobItemStatus.SKIPPED ||
                    it.status == BatchJobItemStatus.AWAITING_SELECTION
            }
            val now = SystemClock.elapsedRealtime()
            // Throttle foreground notifications to at most four updates per second. Always allow
            // the final update so the completed count is not hidden by the throttle window.
            if (finished < items.size && now - lastForegroundUpdateAtMillis < NOTIFICATION_UPDATE_INTERVAL_MS) {
                return
            }
            lastForegroundUpdateAtMillis = now
            val percent = (finished * 100 / items.size).coerceIn(0, 100)
            val activeItem = items.firstOrNull { it.status == BatchJobItemStatus.DOWNLOADING }
                ?: items.firstOrNull { it.status == BatchJobItemStatus.MATCHING }
            val activeTitle = activeItem?.let {
                database.dynamicPlaylistDao().getEntry(it.entryId)?.title
            }?.takeIf(String::isNotBlank)
            val activePosition = (finished + if (activeItem == null) 0 else 1).coerceAtMost(items.size)
            val contentText = when {
                activeItem == null -> "$finished/${items.size} tracks processed"
                activeItem.status == BatchJobItemStatus.MATCHING ->
                    "Matching $activePosition/${items.size}: ${activeTitle ?: "Track"}"
                else -> "Downloading $activePosition/${items.size}: ${activeTitle ?: "Track"}"
            }
            aggregate = AggregateProgress(percent, finished, items.size)
            publishWorkProgress()
            setForeground(createForegroundInfo(jobId, BatchJobStatus.RUNNING, percent, contentText))
        }
    }

    private suspend fun resolveVideoUrl(
        job: BatchJobEntity,
        item: BatchJobItemEntity,
        entry: com.example.musicplayer.data.local.entity.DynamicPlaylistEntryEntity,
    ): String? {
        item.selectedVideoCanonicalUrl?.takeIf(String::isNotBlank)?.let { return it }
        val playlist = database.dynamicPlaylistDao().getPlaylist(job.dynamicPlaylistId)
            ?: throw IOException("Dynamic playlist was removed.")
        if (playlist.provider != SourceProvider.SPOTIFY) {
            return entry.canonicalTrackUrl?.takeIf(String::isNotBlank)
                ?: throw IOException("The source track has no canonical URL.")
        }

        database.batchJobDao().updateItemProgress(
            item.itemId,
            BatchJobItemStatus.MATCHING,
            item.attemptCount,
            null,
            null,
            null,
        )
        ensureJobActive(job.jobId)
        val snapshot = extractionMutex.withLock {
            ensureJobActive(job.jobId)
            checkProviderCooldown()
            matcher.findCandidates(
                YouTubeTrackMatchInput(
                    sourceTrackId = entry.providerTrackId,
                    title = entry.title,
                    artist = entry.creator,
                    durationMs = entry.durationMs,
                ),
            ).getOrElse { throw it }
        }
        ensureJobActive(job.jobId)
        database.dynamicPlaylistDao().updateEntry(
            entry.copy(matchSnapshotJson = snapshotCodec.encode(snapshot)),
        )
        val best = snapshot.candidates.firstOrNull()
            ?: throw IOException("No YouTube candidates were found for this Spotify track.")

        if (best.score < MIN_AUTO_MATCH_SCORE) {
            ensureJobActive(job.jobId)
            database.batchJobDao().updateItemProgress(
                item.itemId,
                BatchJobItemStatus.AWAITING_SELECTION,
                (item.attemptCount - 1).coerceAtLeast(0),
                "MATCH_REVIEW_REQUIRED",
                "Choose the correct YouTube result before downloading this track.",
                null,
            )
            return null
        }

        database.batchJobDao().setItemSelection(
            item.itemId,
            best.video.videoId,
            best.video.url,
            BatchJobItemStatus.DOWNLOADING,
        )
        return best.video.url
    }

    private suspend fun downloadAndPublish(
        directory: File,
        title: String,
        identity: String,
        option: YouTubeStreamOption,
        workId: String,
        report: suspend (BatchTransferPhase, Long, Long) -> Unit,
    ): File {
        val safeTitle = DownloadFilePublisher.sanitizeFileName(title)
        DownloadFilePublisher.findPublishedBatchFile(directory, safeTitle, option.extension, identity, BatchAudioFile::hasAudio)?.let { return it }
        if (option.kind == StreamKind.VIDEO_ONLY && !option.pairedAudioUrl.isNullOrBlank()) {
            val stagedFiles = mutableListOf<File>()
            fun stage(suffix: String): File =
                DownloadFilePublisher.createTemporaryFile(directory, "$workId-$suffix").also { stagedFiles += it }
            try {
                val videoTemp = stage("video")
                val audioTemp = stage("audio")
                val muxTemp = stage("mux")
                downloadToFile(option.streamUrl, videoTemp, BatchTransferPhase.VIDEO, report)
                report(BatchTransferPhase.AUDIO, 0, 0)
                downloadToFile(option.pairedAudioUrl, audioTemp, BatchTransferPhase.AUDIO, report)
                report(BatchTransferPhase.PROCESSING, 0, 0)
                if (!NativeMediaMuxer.mux(videoTemp, audioTemp, muxTemp)) {
                    throw IOException("The selected video/audio streams could not be muxed into MP4.")
                }
                return DownloadFilePublisher.publish(
                    muxTemp, directory, safeTitle, "mp4",
                    identityKey = identity, requireSupportedExtension = true, validateMedia = BatchAudioFile::hasAudio,
                )
            } finally {
                stagedFiles.forEach { it.delete() }
            }
        }

        val temp = DownloadFilePublisher.createTemporaryFile(directory, workId)
        try {
            downloadToFile(option.streamUrl, temp, BatchTransferPhase.FILE, report)
            report(BatchTransferPhase.PROCESSING, 0, 0)
            return DownloadFilePublisher.publish(
                temp,
                directory,
                safeTitle,
                option.extension,
                identityKey = identity,
                requireSupportedExtension = true,
                validateMedia = BatchAudioFile::hasAudio,
            )
        } finally {
            temp.delete()
        }
    }

    private suspend fun downloadToFile(
        url: String,
        target: File,
        phase: BatchTransferPhase,
        report: suspend (BatchTransferPhase, Long, Long) -> Unit,
    ) {
        val jobContext = currentCoroutineContext()
        var lastUpdate = 0L
        downloadBatchMedia(
            OkHttpDownloader.sharedClient, url, target,
            checkActive = {
                jobContext.ensureActive()
                if (isStopped) throw CancellationException("Batch download was stopped.")
            },
            onBytes = { bytes, total ->
                val now = SystemClock.elapsedRealtime()
                if (bytes == 0L || bytes == total || now - lastUpdate >= NOTIFICATION_UPDATE_INTERVAL_MS) {
                    lastUpdate = now
                    report(phase, bytes, total)
                }
            },
        )
    }

    private suspend fun failItem(item: BatchJobItemEntity, code: String, message: String) {
        database.batchJobDao().updateItemProgress(
            item.itemId,
            BatchJobItemStatus.FAILED,
            item.attemptCount,
            code,
            message,
            null,
        )
    }

    /** Never persist expiring media URLs or query tokens in durable job error fields. */
    private fun safeErrorMessage(error: Throwable): String {
        val raw = error.message ?: error.javaClass.simpleName
        val withoutUrls = raw.replace(Regex("(?i)https?://[^\\s\\\"']+"), "[url]")
        val withoutTokens = withoutUrls.replace(
            Regex("(?i)(sig|signature|token|expire|key)=([^&\\s]+)"),
        ) { match -> "${match.groupValues[1]}=[redacted]" }
        return withoutTokens.replace(Regex("[\\r\\n\\t]+"), " ").take(MAX_ERROR_MESSAGE_LENGTH)
    }

    private fun isRateLimited(error: Throwable): Boolean =
        generateSequence(error) { it.cause }.any {
            it is ReCaptchaException ||
                it is RateLimitedDownloadException ||
                rateLimitStatusPattern.containsMatchIn(it.message.orEmpty()) ||
                it.message.orEmpty().contains("captcha", ignoreCase = true) ||
                it.message.orEmpty().contains("rate limit", ignoreCase = true)
        }

    private fun isTransient(error: Throwable): Boolean =
        error is TransientBatchDownloadException ||
            generateSequence(error) { it.cause }.any {
                it is java.net.SocketTimeoutException ||
                    (it is IOException && (
                        it.message.orEmpty().contains("network", ignoreCase = true) ||
                            it.message.orEmpty().contains("connection", ignoreCase = true) ||
                            it.message.orEmpty().contains("timeout", ignoreCase = true) ||
                            it.message.orEmpty().contains("temporarily", ignoreCase = true) ||
                            it.message.orEmpty().contains("HTTP 408") ||
                            Regex("HTTP 5[0-9]{2}").containsMatchIn(it.message.orEmpty()) ||
                            it.message.orEmpty().contains("stream was interrupted", ignoreCase = true) ||
                            it.message.orEmpty().contains("unable to resolve host", ignoreCase = true) ||
                            it.message.orEmpty().contains("failed to connect", ignoreCase = true) ||
                            it.message.orEmpty().contains("connection reset", ignoreCase = true) ||
                            it.message.orEmpty().contains("unexpected end of stream", ignoreCase = true)
                        ))
            }

    private fun retryDelay(attempt: Int): Long =
        (BASE_RETRY_MS * (1L shl (attempt - 1).coerceIn(0, 8))).coerceAtMost(MAX_RETRY_MS)

    private fun ensureNotificationChannel() {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Playlist downloads", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    private fun createForegroundInfo(
        jobId: String,
        status: BatchJobStatus,
        progress: Int,
        contentText: String = status.name.lowercase().replace('_', ' '),
    ): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Playlist download")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, progress == 0)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(jobId.hashCode(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(jobId.hashCode(), notification)
        }
    }

    private fun checkProviderCooldown() {
        val remaining = BatchProviderExtractionGate.remainingCooldownMillis(applicationContext)
        if (rateLimited.get() || remaining > 0L) {
            throw RateLimitedDownloadException("Provider cooldown is active.", remaining, alreadyPaused = true)
        }
    }

    private fun BatchJobItemEntity.inRateLimitCooldown(now: Long): Boolean =
        status == BatchJobItemStatus.RETRY_WAIT && lastErrorCode == "RATE_LIMITED" && (nextRetryAt ?: 0L) > now

    companion object {
        const val KEY_JOB_ID = "batch_job_id"
        const val WORK_TAG = "musicplayer_playlist_batch"
        const val CHANNEL_ID = "playlist_batch_channel"
        const val KEY_PROGRESS = "batch_progress"
        const val KEY_FINISHED = "batch_finished_items"
        const val KEY_TOTAL = "batch_total_items"
        private const val MIN_AUTO_MATCH_SCORE = 0.72
        private const val NOTIFICATION_UPDATE_INTERVAL_MS = 250L
        private const val BASE_RETRY_MS = 30_000L
        private const val MAX_RETRY_MS = 30 * 60 * 1_000L
        private const val RATE_LIMIT_RETRY_MS = 60_000L
        private const val MIN_RATE_LIMIT_RETRY_MS = 1_000L
        private val rateLimitStatusPattern = Regex("\\b(?:HTTP|status)\\s+429\\b", RegexOption.IGNORE_CASE)
        private val pendingStatuses = setOf(
            BatchJobItemStatus.PENDING,
            BatchJobItemStatus.QUEUED,
            BatchJobItemStatus.RETRY_WAIT,
        )
        private val inProgressStatuses = setOf(
            BatchJobStatus.QUEUED,
            BatchJobStatus.RUNNING,
            BatchJobStatus.PAUSED_RATE_LIMITED,
        )
        private const val MAX_ERROR_MESSAGE_LENGTH = 400
    }
}
