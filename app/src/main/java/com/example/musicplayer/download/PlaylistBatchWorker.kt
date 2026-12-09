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
import com.example.musicplayer.R
import com.example.musicplayer.data.local.AppDatabase
import com.example.musicplayer.data.local.StorageScanner
import com.example.musicplayer.data.local.entity.BatchJobItemEntity
import com.example.musicplayer.data.local.entity.BatchJobItemStatus
import com.example.musicplayer.data.local.entity.BatchJobStatus
import com.example.musicplayer.data.source.SourceProvider
import com.example.musicplayer.data.youtube.OkHttpDownloader
import com.example.musicplayer.data.youtube.StreamKind
import com.example.musicplayer.data.youtube.YouTubeMatchSnapshotCodec
import com.example.musicplayer.data.youtube.YouTubeTrackMatchInput
import com.example.musicplayer.data.youtube.YouTubeTrackMatcher
import com.example.musicplayer.data.youtube.YouTubeRepository
import com.example.musicplayer.data.youtube.YouTubeStreamOption
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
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
import okhttp3.Request
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

/**
 * NewPipe's extractor is process-global. Share one extraction mutex and short-lived provider
 * cooldown across all playlist workers so concurrent jobs do not amplify a 429/Recaptcha response.
 */
private object BatchProviderExtractionGate {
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
    private val rateLimited = AtomicBoolean(false)
    private val retryRequired = AtomicBoolean(false)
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

            ensureNotificationChannel()
            setForeground(createForegroundInfo(jobId, job.status, 0))
            jobs.recoverInterruptedItems(jobId)
            jobs.recoverInterruptedMatches(jobId)
            val now = System.currentTimeMillis()
            val rateLimitCooldownUntil = jobs.getJobItems(jobId)
                .filter {
                    it.status == BatchJobItemStatus.RETRY_WAIT &&
                        it.lastErrorCode == "RATE_LIMITED"
                }
                .mapNotNull { it.nextRetryAt }
                .maxOrNull()
            if (rateLimitCooldownUntil != null && rateLimitCooldownUntil > now) {
                jobs.updateJobStatus(
                    jobId,
                    BatchJobStatus.PAUSED_RATE_LIMITED,
                    now,
                    "Waiting for the provider rate-limit cooldown to expire.",
                )
                return@withContext Result.retry()
            }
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

            val allItems = jobs.getJobItems(jobId)
            val pending = allItems.filter {
                it.status == BatchJobItemStatus.PENDING ||
                    it.status == BatchJobItemStatus.QUEUED ||
                    it.status == BatchJobItemStatus.RETRY_WAIT
            }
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

            if (jobs.getJob(jobId)?.status == BatchJobStatus.CANCELLED) {
                return@withContext Result.success()
            }
            val latest = jobs.getJobItems(jobId)
            val hasRateLimitCooldown = latest.any {
                it.status == BatchJobItemStatus.RETRY_WAIT &&
                    it.lastErrorCode == "RATE_LIMITED" &&
                    (it.nextRetryAt ?: Long.MAX_VALUE) > System.currentTimeMillis()
            }
            if (rateLimited.get() || hasRateLimitCooldown) {
                jobs.updateJobStatus(
                    jobId,
                    BatchJobStatus.PAUSED_RATE_LIMITED,
                    System.currentTimeMillis(),
                    "The provider rate-limited playlist extraction or download.",
                )
                return@withContext Result.retry()
            }
            if (retryRequired.get()) {
                jobs.updateJobStatus(jobId, BatchJobStatus.QUEUED, System.currentTimeMillis(), null)
                return@withContext Result.retry()
            }

            val waiting = latest.any {
                it.status == BatchJobItemStatus.PENDING ||
                    it.status == BatchJobItemStatus.QUEUED ||
                    it.status == BatchJobItemStatus.RETRY_WAIT ||
                    it.status == BatchJobItemStatus.DOWNLOADING ||
                    it.status == BatchJobItemStatus.MATCHING
            }
            if (waiting) {
                jobs.updateJobStatus(jobId, BatchJobStatus.QUEUED, System.currentTimeMillis(), null)
                return@withContext Result.retry()
            }

            val finalStatus = resolveBatchJobFinalStatus(latest)
            database.withTransaction {
                if (jobs.getJob(jobId)?.status != BatchJobStatus.CANCELLED) {
                    val completedAt = System.currentTimeMillis()
                    jobs.updateJobStatus(jobId, finalStatus, completedAt, null)
                    if (finalStatus == BatchJobStatus.COMPLETED) {
                        playlists.updateLastSuccessfulSync(job.dynamicPlaylistId, completedAt)
                    }
                }
            }
            Result.success()
        } catch (cancelled: CancellationException) {
            jobs.recoverInterruptedItems(jobId)
            jobs.recoverInterruptedMatches(jobId)
            if (jobs.getJob(jobId)?.status != BatchJobStatus.CANCELLED) {
                jobs.updateJobStatus(jobId, BatchJobStatus.QUEUED, System.currentTimeMillis(), null)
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

    private suspend fun processItem(
        job: com.example.musicplayer.data.local.entity.BatchJobEntity,
        originalItem: BatchJobItemEntity,
        directory: File,
    ) {
        val jobs = database.batchJobDao()
        val now = System.currentTimeMillis()
        if (jobs.claimItem(originalItem.itemId, now) != 1) {
            val current = jobs.getJobItem(job.jobId, originalItem.entryId)
            if (current?.status == BatchJobItemStatus.RETRY_WAIT) retryRequired.set(true)
            return
        }
        val item = jobs.getJobItem(job.jobId, originalItem.entryId) ?: return
        val entry = database.dynamicPlaylistDao().getEntry(item.entryId)
            ?: return failItem(item, "MISSING_ENTRY", "Playlist occurrence no longer exists.")
        val attempt = item.attemptCount

        try {
            ensureJobActive(job.jobId)
            // A previous process may have published the file and died before the Room transaction.
            val existingPath = item.outputPath?.let { File(it) }?.takeIf { it.isFile && it.length() > 0L }
                ?: entry.mediaId?.let { database.mediaDao().findById(it)?.filePath?.let { path -> File(path) } }
                    ?.takeIf { it.isFile && it.length() > 0L }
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

            // NewPipe is not treated as a concurrent metadata API. Only the actual file transfers
            // run in parallel; stream URLs are extracted immediately before each item download.
            val streamBundle = extractionMutex.withLock {
                ensureJobActive(job.jobId)
                if (rateLimited.get()) throw RateLimitedDownloadException("Playlist extraction is paused after a provider rate limit.")
                BatchProviderExtractionGate.remainingCooldownMillis(applicationContext).takeIf { it > 0L }?.let { remaining ->
                    throw RateLimitedDownloadException("Provider cooldown is active.", remaining)
                }
                youtube.getStreamOptions(sourceUrl).getOrElse { throw it }
            }
            val format = item.formatPreference ?: job.formatPreference
            ensureJobActive(job.jobId)
            val selected = selectStream(streamBundle.streams, format)
                ?: throw IOException("No compatible stream is available for the requested format.")

            val identity = "${job.dynamicPlaylistId}:${entry.providerTrackId ?: entry.canonicalTrackUrl ?: entry.occurrenceKey}"
            val published = downloadAndPublish(
                directory = directory,
                title = entry.title,
                identity = identity,
                option = selected,
                workId = "${job.jobId}-${item.itemId}",
            )
            ensureJobActive(job.jobId)
            BatchMediaRegistrationRepository(database, StorageScanner(applicationContext))
                .registerPublishedOutput(job.jobId, job.dynamicPlaylistId, entry.entryId, published)
            ensureJobActive(job.jobId)
            jobs.updateItemProgress(
                item.itemId, BatchJobItemStatus.SUCCEEDED, attempt, null, null, null,
            )
        } catch (cancelled: CancellationException) {
            jobs.releaseItemAfterCancellation(item.itemId)
            throw cancelled
        } catch (error: Exception) {
            val message = safeErrorMessage(error)
            if (isRateLimited(error)) {
                rateLimited.set(true)
                val cooldownMs = (error as? RateLimitedDownloadException)?.retryAfterMs
                    ?.coerceAtLeast(MIN_RATE_LIMIT_RETRY_MS) ?: RATE_LIMIT_RETRY_MS
                BatchProviderExtractionGate.pauseFor(applicationContext, cooldownMs)
                jobs.updateItemProgress(
                    item.itemId,
                    BatchJobItemStatus.RETRY_WAIT,
                    attempt,
                    "RATE_LIMITED",
                    message,
                    System.currentTimeMillis() + cooldownMs,
                )
            } else if (isTransient(error) && attempt < job.maxItemAttempts) {
                retryRequired.set(true)
                jobs.updateItemProgress(
                    item.itemId,
                    BatchJobItemStatus.RETRY_WAIT,
                    attempt,
                    "TRANSIENT",
                    message,
                    System.currentTimeMillis() + retryDelay(attempt),
                )
            } else {
                failItem(item, if (isTransient(error)) "ATTEMPTS_EXHAUSTED" else "PERMANENT", message)
            }
        } finally {
            if (currentCoroutineContext().isActive) updateAggregateProgress(job.jobId)
        }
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
            setProgress(androidx.work.workDataOf(KEY_PROGRESS to percent, KEY_FINISHED to finished, KEY_TOTAL to items.size))
            setForeground(createForegroundInfo(jobId, BatchJobStatus.RUNNING, percent, contentText))
        }
    }

    private suspend fun resolveVideoUrl(
        job: com.example.musicplayer.data.local.entity.BatchJobEntity,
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
            if (rateLimited.get()) throw RateLimitedDownloadException("Playlist matching is paused after a provider rate limit.")
            BatchProviderExtractionGate.remainingCooldownMillis(applicationContext).takeIf { it > 0L }?.let { remaining ->
                throw RateLimitedDownloadException("Provider cooldown is active.", remaining)
            }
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

    private fun selectStream(
        options: List<YouTubeStreamOption>,
        preference: String,
    ): YouTubeStreamOption? {
        options.firstOrNull { it.id == preference }?.let { exact ->
            if (exact.kind != StreamKind.VIDEO_ONLY ||
                (exact.extension.equals("mp4", ignoreCase = true) && !exact.pairedAudioUrl.isNullOrBlank())
            ) {
                return exact
            }
        }

        val audio = options.filter { it.kind == StreamKind.AUDIO_ONLY }
            .sortedByDescending { it.bitrateKbps }
        val video = options.filter {
            it.kind == StreamKind.VIDEO_ONLY &&
                it.extension.equals("mp4", ignoreCase = true) &&
                !it.pairedAudioUrl.isNullOrBlank()
        }.sortedByDescending {
            it.resolution?.filter(Char::isDigit)?.toIntOrNull() ?: 0
        }
        val requestedHeight = Regex("(\\d{3,4})p", RegexOption.IGNORE_CASE)
            .find(preference)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val wantsVideo = preference.startsWith("video", ignoreCase = true) ||
            requestedHeight != null || preference.equals("mp4", ignoreCase = true)
        val wantsM4a = preference.equals("m4a", ignoreCase = true) ||
            preference.startsWith("audio_m4a", ignoreCase = true)
        val wantsOpus = preference.equals("opus", ignoreCase = true) ||
            preference.startsWith("audio_opus", ignoreCase = true)

        return when {
            wantsVideo -> requestedHeight?.let { height ->
                video.firstOrNull { option ->
                    option.resolution?.filter(Char::isDigit)?.toIntOrNull() == height
                }
            } ?: video.firstOrNull() ?: options.filter { it.kind == StreamKind.MUXED_VIDEO }
                .maxByOrNull { it.resolution?.filter(Char::isDigit)?.toIntOrNull() ?: 0 }
            wantsM4a -> audio.firstOrNull { it.extension.equals("m4a", ignoreCase = true) }
                ?: audio.firstOrNull()
            wantsOpus -> audio.firstOrNull { it.extension.equals("opus", ignoreCase = true) }
                ?: audio.firstOrNull()
            else -> audio.firstOrNull() ?: options.filter { it.kind == StreamKind.MUXED_VIDEO }
                .maxByOrNull { it.bitrateKbps }
        }
    }

    private suspend fun downloadAndPublish(
        directory: File,
        title: String,
        identity: String,
        option: YouTubeStreamOption,
        workId: String,
    ): File {
        val safeTitle = DownloadFilePublisher.sanitizeFileName(title)
        if (option.kind == StreamKind.VIDEO_ONLY && !option.pairedAudioUrl.isNullOrBlank()) {
            val videoTemp = DownloadFilePublisher.createTemporaryFile(directory, "${workId}-video")
            val audioTemp = DownloadFilePublisher.createTemporaryFile(directory, "${workId}-audio")
            val muxTemp = DownloadFilePublisher.createTemporaryFile(directory, "${workId}-mux")
            try {
                downloadToFile(option.streamUrl, videoTemp)
                downloadToFile(option.pairedAudioUrl, audioTemp)
                if (!NativeMediaMuxer.mux(videoTemp, audioTemp, muxTemp)) {
                    throw IOException("The selected video/audio streams could not be muxed into MP4.")
                }
                return DownloadFilePublisher.publish(
                    muxTemp, directory, safeTitle, "mp4",
                    identityKey = identity, requireSupportedExtension = true,
                )
            } finally {
                videoTemp.delete()
                audioTemp.delete()
                muxTemp.delete()
            }
        }

        val temp = DownloadFilePublisher.createTemporaryFile(directory, workId)
        try {
            downloadToFile(option.streamUrl, temp)
            return DownloadFilePublisher.publish(
                temp,
                directory,
                safeTitle,
                option.extension,
                identityKey = identity,
                requireSupportedExtension = true,
            )
        } finally {
            temp.delete()
        }
    }

    private suspend fun downloadToFile(url: String, target: File) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", OkHttpDownloader.DESKTOP_USER_AGENT)
            .build()
        val response = try {
            OkHttpDownloader.sharedClient.newCall(request).execute()
        } catch (error: IOException) {
            if (isStopped || !currentCoroutineContext().isActive) {
                throw CancellationException("Batch download was cancelled.").apply { initCause(error) }
            }
            throw TransientBatchDownloadException("Network request failed during batch download.", error)
        }
        response.use {
            if (it.code == 429) {
                val retryAfterMs = RetryAfterParser.parseMillis(
                    it.header("Retry-After"),
                    System.currentTimeMillis(),
                )
                throw RateLimitedDownloadException("HTTP 429 from media host.", retryAfterMs)
            }
            if (it.code == 408 || it.code in 500..599) {
                throw TransientBatchDownloadException("HTTP ${it.code} while downloading media.")
            }
            if (!it.isSuccessful) throw IOException("HTTP ${it.code} while downloading media.")
            val body = it.body ?: throw IOException("Media host returned an empty response.")
            val expectedLength = body.contentLength()
            var downloaded = 0L
            var completed = false
            try {
                body.byteStream().use { input ->
                    FileOutputStream(target).use { output ->
                        val buffer = ByteArray(IO_BUFFER_BYTES)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            if (isStopped) throw CancellationException("Batch download was stopped.")
                            val count = try {
                                input.read(buffer)
                            } catch (error: IOException) {
                                if (isStopped || !currentCoroutineContext().isActive) {
                                    throw CancellationException("Batch download was cancelled.").apply { initCause(error) }
                                }
                                throw TransientBatchDownloadException("Media stream was interrupted.", error)
                            }
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            downloaded += count
                        }
                        output.flush()
                        output.fd.sync()
                    }
                }
                if (downloaded <= 0L) throw IOException("Downloaded media was empty.")
                if (expectedLength > 0L && downloaded != expectedLength) {
                    throw TransientBatchDownloadException("Media transfer ended before all bytes arrived.")
                }
                completed = true
            } finally {
                if (!completed) target.delete()
            }
        }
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
                it.message.orEmpty().contains("429") ||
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

    private class TransientBatchDownloadException(message: String, cause: Throwable? = null) :
        IOException(message, cause)

    private class RateLimitedDownloadException(
        message: String,
        val retryAfterMs: Long? = null,
    ) : IOException(message)

    companion object {
        const val KEY_JOB_ID = "batch_job_id"
        const val WORK_TAG = "musicplayer_playlist_batch"
        const val CHANNEL_ID = "playlist_batch_channel"
        const val KEY_PROGRESS = "batch_progress"
        const val KEY_FINISHED = "batch_finished_items"
        const val KEY_TOTAL = "batch_total_items"
        private const val MIN_AUTO_MATCH_SCORE = 0.72
        private const val NOTIFICATION_UPDATE_INTERVAL_MS = 250L
        private const val IO_BUFFER_BYTES = 64 * 1024
        private const val BASE_RETRY_MS = 30_000L
        private const val MAX_RETRY_MS = 30 * 60 * 1_000L
        private const val RATE_LIMIT_RETRY_MS = 60_000L
        private const val MIN_RATE_LIMIT_RETRY_MS = 1_000L
        private const val MAX_RATE_LIMIT_RETRY_SECONDS = 6 * 60 * 60L
        private const val MAX_ERROR_MESSAGE_LENGTH = 400
    }
}
