package com.example.musicplayer.download

// Context: WorkManager execution for single-item media downloads.

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.musicplayer.R
import com.example.musicplayer.data.local.MediaLibraryRepository
import com.example.musicplayer.data.youtube.OkHttpDownloader
import java.io.File
import com.example.musicplayer.data.youtube.YouTubeRepository
import com.example.musicplayer.data.youtube.YouTubeStreamOption
import com.example.musicplayer.data.youtube.YouTubeRateLimitException
import java.io.IOException
import java.util.concurrent.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Downloads to temporary files and atomically publishes only completed media.
 * WorkManager interruptions propagate as cancellation so its own stop/retry policy remains intact.
 */
class MediaDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    private var refreshed: YouTubeStreamOption? = null

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val title = inputData.getString(KEY_TITLE).orEmpty().ifBlank { "YouTube_Media" }
        val label = inputData.getString(KEY_LABEL).orEmpty()
        val extension = inputData.getString(KEY_EXTENSION).orEmpty().ifBlank { "mp4" }
        val isAudioOnly = inputData.getBoolean(KEY_IS_AUDIO_ONLY, false)
        val videoUrl = inputData.getString(KEY_VIDEO_URL)
        val audioUrl = inputData.getString(KEY_AUDIO_URL)
        val pairedAudioUrl = inputData.getString(KEY_PAIRED_AUDIO_URL)
        val sanitizedTitle = sanitizeFilename(title)
        val safeId = id.toString()
        val tempVideoFile = File(applicationContext.cacheDir, "vid_" + safeId + ".mp4")
        val tempAudioFile = File(applicationContext.cacheDir, "aud_" + safeId + ".m4a")

        try {
            if (BatchProviderExtractionGate.remainingCooldownMillis(applicationContext) > 0) {
                return@withContext Result.retry()
            }
            ensureNotificationChannel()
            setForeground(createForegroundInfo(title, STAGE_DOWNLOADING, 0))
            emitProgress(title, label, STAGE_DOWNLOADING, 0, 0L, 0L)

            val outputFile = if (isAudioOnly) {
                val sourceUrl = audioUrl ?: return@withContext failureData(title, label, "Missing audio URL")
                val directory = downloadDirectory(Environment.DIRECTORY_MUSIC)
                downloadAndPublish(
                    sourceUrl, directory, sanitizedTitle, extension, safeId,
                    title, label,
                )
            } else if (pairedAudioUrl.isNullOrBlank()) {
                val sourceUrl = videoUrl ?: return@withContext failureData(title, label, "Missing video URL")
                val directory = downloadDirectory(Environment.DIRECTORY_MOVIES)
                downloadAndPublish(
                    sourceUrl, directory, sanitizedTitle, extension, safeId,
                    title, label,
                )
            } else {
                val sourceVideoUrl = videoUrl ?: return@withContext failureData(title, label, "Missing video URL")
                downloadToFile(sourceVideoUrl, tempVideoFile, title, label, STAGE_VIDEO)
                downloadToFile(pairedAudioUrl, tempAudioFile, title, label, STAGE_AUDIO)

                setForeground(createForegroundInfo(title, STAGE_MUXING, 92))
                emitProgress(title, label, STAGE_MUXING, 92, tempVideoFile.length() + tempAudioFile.length(), 0L)

                val directory = downloadDirectory(Environment.DIRECTORY_MOVIES)
                val muxTemp = DownloadFilePublisher.createTemporaryFile(directory, safeId + "-mux")
                try {
                    if (!NativeMediaMuxer.mux(tempVideoFile, tempAudioFile, muxTemp)) {
                        throw IOException("Native MP4 muxing failed")
                    }
                    currentCoroutineContext().ensureActive()
                    DownloadFilePublisher.publish(muxTemp, directory, sanitizedTitle, "mp4")
                } finally {
                    muxTemp.delete()
                }
            }

            // Room registration is best-effort after the final file has been atomically published.
            MediaLibraryRepository.create(applicationContext).insertDownloadedMedia(outputFile)
            Result.success(
                workDataOf(
                    KEY_TITLE to title,
                    KEY_LABEL to label,
                    KEY_PROGRESS_PERCENT to 100,
                    KEY_STAGE to STAGE_COMPLETED,
                    KEY_BYTES_DOWNLOADED to outputFile.length(),
                    KEY_OUTPUT_PATH to outputFile.absolutePath,
                ),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (limited: RateLimitedDownloadException) {
            if (!limited.alreadyPaused) BatchProviderExtractionGate.pauseFor(applicationContext, limited.retryAfterMs ?: 60_000L)
            if (runAttemptCount < MAX_AUTOMATIC_RETRIES) Result.retry()
            else failureData(title, label, "Provider rate limit reached. Retry later.")
        } catch (transient: TransientBatchDownloadException) {
            if (runAttemptCount < MAX_AUTOMATIC_RETRIES) {
                Result.retry()
            } else {
                failureData(title, label, transient.message ?: "Network download failed")
            }
        } catch (error: Exception) {
            failureData(title, label, error.message ?: "Download failed")
        } finally {
            tempVideoFile.delete()
            tempAudioFile.delete()
        }
    }

    private suspend fun downloadAndPublish(
        url: String,
        directory: File,
        baseName: String,
        extension: String,
        workId: String,
        title: String,
        label: String,
    ): File {
        val temp = DownloadFilePublisher.createTemporaryFile(directory, workId)
        try {
            downloadToFile(url, temp, title, label, STAGE_DOWNLOADING)
            currentCoroutineContext().ensureActive()
            return DownloadFilePublisher.publish(temp, directory, baseName, refreshed?.extension ?: extension)
        } finally {
            temp.delete()
        }
    }

    private fun downloadDirectory(type: String): File {
        val directory = File(
            Environment.getExternalStoragePublicDirectory(type),
            APP_SUBFOLDER,
        )
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Could not create media download directory")
        }
        DownloadFilePublisher.cleanupAbandonedTemporaryFiles(directory)
        return directory
    }

    private suspend fun downloadToFile(
        url: String,
        targetFile: File,
        title: String,
        label: String,
        stage: String,
    ) {
        val context = currentCoroutineContext()
        val pairedAudio = stage == STAGE_AUDIO
        suspend fun transfer(source: String) {
            val acceleration = if (inputData.getBoolean(KEY_IS_AUDIO_ONLY, false)) {
                AudioAcceleration(
                    unmetered = {
                        try {
                            val network = applicationContext.getSystemService(ConnectivityManager::class.java)
                            network?.isActiveNetworkMetered == false &&
                                BatchProviderExtractionGate.remainingCooldownMillis(applicationContext) == 0L
                        } catch (_: SecurityException) {
                            false
                        }
                    },
                    pauseFor = { BatchProviderExtractionGate.pauseFor(applicationContext, it) },
                )
            } else null
            var lastNotification = if (stage == STAGE_DOWNLOADING) SystemClock.elapsedRealtime() else 0L
            withTransferProgress(report = { stats ->
                val now = SystemClock.elapsedRealtime()
                val percent = stats.percent ?: 0
                emitProgress(title, label, stage, percent, stats.bytes, stats.total, stats.bytesPerSecond)
                if (lastNotification == 0L || now - lastNotification >= 1_000L) {
                    lastNotification = now
                    setForeground(createForegroundInfo(title, stage, percent, stats))
                }
            }) { update ->
                downloadBatchMedia(
                    OkHttpDownloader.sharedClient, source, targetFile,
                    acceleration = acceleration,
                    onBytes = { bytes, total -> update(bytes, total) },
                    checkActive = {
                        context.ensureActive()
                        if (isStopped) throw CancellationException("Download cancelled")
                    },
                )
            }
        }

        // If the video URL was refreshed, its companion audio URL is already fresh too.
        val source = if (pairedAudio) refreshed?.pairedAudioUrl ?: url else url
        try {
            transfer(source)
        } catch (rejected: BatchMediaUrlRejected) {
            if (refreshed != null) throw rejected
            emitProgress(title, label, "Refreshing stream", 0, 0, 0)
            val option = refreshOption() ?: throw rejected
            refreshed = option
            val replacement = if (pairedAudio) option.pairedAudioUrl else option.streamUrl
            if (replacement.isNullOrBlank() || replacement == source) throw rejected
            transfer(replacement)
        }
    }

    private suspend fun refreshOption(): YouTubeStreamOption? {
        val request = DownloadRepository(WorkManager.getInstance(applicationContext), applicationContext)
            .getRetryRequest(id) ?: return null
        val source = request.sourceVideoUrl ?: return null
        return BatchProviderExtractionGate.mutex.withLock {
            val remaining = BatchProviderExtractionGate.remainingCooldownMillis(applicationContext)
            if (remaining > 0) throw RateLimitedDownloadException("Provider cooldown", remaining, alreadyPaused = true)
            val bundle = YouTubeRepository().getStreamOptions(source, directFilesOnly = true).getOrElse { error ->
                currentCoroutineContext().ensureActive()
                val limited = generateSequence(error) { it.cause }.filterIsInstance<YouTubeRateLimitException>().firstOrNull()
                if (limited != null) throw RateLimitedDownloadException("Provider cooldown", RetryAfterParser.parseMillis(limited.retryAfter))
                if (error is IOException) throw TransientBatchDownloadException("Could not refresh the stream.", error)
                return@withLock null
            }
            selectRetryOption(request, bundle.streams)
        }
    }

    private suspend fun emitProgress(
        title: String, label: String, stage: String, percent: Int, bytes: Long, total: Long, speed: Long = 0,
    ) {
        setProgress(
            workDataOf(
                KEY_TITLE to title,
                KEY_LABEL to label,
                KEY_PROGRESS_PERCENT to percent,
                KEY_STAGE to stage,
                KEY_BYTES_DOWNLOADED to bytes,
                KEY_TOTAL_BYTES to total,
                KEY_SPEED to speed,
            ),
        )
    }

    private fun failureData(title: String, label: String, message: String): Result =
        Result.failure(
            workDataOf(
                KEY_TITLE to title,
                KEY_LABEL to label,
                KEY_PROGRESS_PERCENT to 0,
                KEY_STAGE to STAGE_FAILED,
                KEY_ERROR_MESSAGE to message,
            ),
        )

    private fun createForegroundInfo(
        title: String, stage: String, percent: Int, stats: TransferStats? = null,
    ): ForegroundInfo {
        val detail = stats?.let {
            val progress = it.percent?.let { value -> "$value% · " }.orEmpty()
            "$progress${it.details()}"
        } ?: stage
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (stats == null) stage else "$stage · $detail"))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent, stats?.percent == null)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(id.hashCode(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(id.hashCode(), notification)
    }

    private fun ensureNotificationChannel() {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Media Downloads", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    private fun sanitizeFilename(raw: String): String =
        raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(80).ifBlank { "download" }

    companion object {
        const val CHANNEL_ID = "download_channel"
        const val WORK_TAG = "musicplayer_download"
        const val APP_SUBFOLDER = "MusicPlayer2"
        const val KEY_VIDEO_URL = "key_video_url"
        const val KEY_AUDIO_URL = "key_audio_url"
        const val KEY_TITLE = "key_title"
        const val KEY_LABEL = "key_label"
        const val KEY_EXTENSION = "key_extension"
        const val KEY_IS_AUDIO_ONLY = "key_is_audio_only"
        const val KEY_PAIRED_AUDIO_URL = "key_paired_audio_url"
        const val KEY_PROGRESS_PERCENT = "key_progress_percent"
        const val KEY_STAGE = "key_stage"
        const val KEY_BYTES_DOWNLOADED = "key_bytes_downloaded"
        const val KEY_TOTAL_BYTES = "key_total_bytes"
        const val KEY_SPEED = "key_bytes_per_second"
        const val KEY_OUTPUT_PATH = "key_output_path"
        const val KEY_ERROR_MESSAGE = "key_error_message"
        const val STAGE_QUEUED = "Queued"
        const val STAGE_DOWNLOADING = "Downloading"
        const val STAGE_VIDEO = "Downloading video"
        const val STAGE_AUDIO = "Downloading audio"
        const val STAGE_MUXING = "Muxing"
        const val STAGE_COMPLETED = "Completed"
        const val STAGE_FAILED = "Failed"
        private const val MAX_AUTOMATIC_RETRIES = 3

        fun buildInputData(
            videoUrl: String?,
            audioUrl: String?,
            title: String,
            label: String,
            extension: String,
            isAudioOnly: Boolean,
            pairedAudioUrl: String?,
        ): Data = workDataOf(
            KEY_VIDEO_URL to videoUrl,
            KEY_AUDIO_URL to audioUrl,
            KEY_TITLE to title,
            KEY_LABEL to label,
            KEY_EXTENSION to extension,
            KEY_IS_AUDIO_ONLY to isAudioOnly,
            KEY_PAIRED_AUDIO_URL to pairedAudioUrl,
        )
    }
}
