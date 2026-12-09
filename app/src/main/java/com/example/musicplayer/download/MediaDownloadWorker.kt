package com.example.musicplayer.download

// Context: WorkManager execution for single-item media downloads.

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.musicplayer.R
import com.example.musicplayer.data.local.MediaLibraryRepository
import com.example.musicplayer.data.youtube.OkHttpDownloader
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * Downloads to temporary files and atomically publishes only completed media.
 * WorkManager interruptions propagate as cancellation so its own stop/retry policy remains intact.
 */
class MediaDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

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
            ensureNotificationChannel()
            setForeground(createForegroundInfo(title, STAGE_DOWNLOADING, 0))
            emitProgress(title, label, STAGE_DOWNLOADING, 0, 0L, 0L)

            val outputFile = if (isAudioOnly) {
                val sourceUrl = audioUrl ?: return@withContext failureData(title, label, "Missing audio URL")
                val directory = downloadDirectory(Environment.DIRECTORY_MUSIC)
                downloadAndPublish(
                    sourceUrl, directory, sanitizedTitle, extension, safeId,
                    title, label, 0, 100,
                )
            } else if (pairedAudioUrl.isNullOrBlank()) {
                val sourceUrl = videoUrl ?: return@withContext failureData(title, label, "Missing video URL")
                val directory = downloadDirectory(Environment.DIRECTORY_MOVIES)
                downloadAndPublish(
                    sourceUrl, directory, sanitizedTitle, extension, safeId,
                    title, label, 0, 100,
                )
            } else {
                val sourceVideoUrl = videoUrl ?: return@withContext failureData(title, label, "Missing video URL")
                downloadToFile(sourceVideoUrl, tempVideoFile, title, label, 0, 70)
                downloadToFile(pairedAudioUrl, tempAudioFile, title, label, 70, 20)

                setForeground(createForegroundInfo(title, STAGE_MUXING, 92))
                emitProgress(title, label, STAGE_MUXING, 92, tempVideoFile.length() + tempAudioFile.length(), 0L)

                val directory = downloadDirectory(Environment.DIRECTORY_MOVIES)
                val muxTemp = DownloadFilePublisher.createTemporaryFile(directory, safeId + "-mux")
                try {
                    if (!NativeMediaMuxer.mux(tempVideoFile, tempAudioFile, muxTemp)) {
                        throw IOException("Native MP4 muxing failed")
                    }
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
        } catch (transient: TransientDownloadException) {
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
        progressStart: Int,
        progressSpan: Int,
    ): File {
        val temp = DownloadFilePublisher.createTemporaryFile(directory, workId)
        try {
            downloadToFile(url, temp, title, label, progressStart, progressSpan)
            return DownloadFilePublisher.publish(temp, directory, baseName, extension)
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
        progressStart: Int,
        progressSpan: Int,
    ) {
        targetFile.parentFile?.let { parent ->
            if (!parent.exists() && !parent.mkdirs()) throw IOException("Could not create temporary directory")
        }
        targetFile.delete()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", OkHttpDownloader.DESKTOP_USER_AGENT)
            .build()

        val response = try {
            OkHttpDownloader.sharedClient.newCall(request).execute()
        } catch (error: IOException) {
            if (isStopped || !currentCoroutineContext().isActive) {
                throw CancellationException("Download cancelled")
            }
            throw TransientDownloadException("Network request failed", error)
        }

        response.use {
            if (!it.isSuccessful) {
                val message = "HTTP " + it.code + " while downloading stream"
                if (it.code == 408 || it.code == 429 || it.code in 500..599) {
                    throw TransientDownloadException(message)
                }
                throw IOException(message)
            }
            val body = it.body ?: throw IOException("Empty response body")
            val totalBytes = body.contentLength().coerceAtLeast(0L)
            var downloaded = 0L
            var lastEmitted = 0L
            var completed = false

            try {
                body.byteStream().use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buffer = ByteArray(IO_BUFFER_BYTES)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            if (isStopped) throw CancellationException("Download cancelled")
                            val read = try {
                                input.read(buffer)
                            } catch (error: IOException) {
                                if (isStopped || !currentCoroutineContext().isActive) {
                                    throw CancellationException("Download cancelled")
                                }
                                throw TransientDownloadException("Network stream was interrupted", error)
                            }
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read

                            if (downloaded - lastEmitted >= PROGRESS_EMIT_INTERVAL_BYTES) {
                                lastEmitted = downloaded
                                val fraction = if (totalBytes > 0L) {
                                    (downloaded.toDouble() / totalBytes.toDouble()).coerceIn(0.0, 1.0)
                                } else 0.5
                                val percent = (progressStart + (fraction * progressSpan).toInt()).coerceIn(0, 99)
                                emitProgress(title, label, STAGE_DOWNLOADING, percent, downloaded, totalBytes)
                                setForeground(createForegroundInfo(title, STAGE_DOWNLOADING, percent))
                            }
                        }
                        output.flush()
                        output.fd.sync()
                    }
                }
                if (downloaded == 0L) throw IOException("Downloaded stream was empty")
                if (totalBytes > 0L && downloaded != totalBytes) {
                    throw TransientDownloadException("Downloaded stream ended before all bytes arrived")
                }
                completed = true
            } finally {
                if (!completed) targetFile.delete()
            }
        }
    }

    private suspend fun emitProgress(title: String, label: String, stage: String, percent: Int, bytes: Long, total: Long) {
        setProgress(
            workDataOf(
                KEY_TITLE to title,
                KEY_LABEL to label,
                KEY_PROGRESS_PERCENT to percent,
                KEY_STAGE to stage,
                KEY_BYTES_DOWNLOADED to bytes,
                KEY_TOTAL_BYTES to total,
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

    private fun createForegroundInfo(title: String, stage: String, percent: Int): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(stage + " (" + percent + "%)")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent, percent == 0)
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

    private class TransientDownloadException(message: String, cause: Throwable? = null) : IOException(message, cause)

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
        const val KEY_OUTPUT_PATH = "key_output_path"
        const val KEY_ERROR_MESSAGE = "key_error_message"
        const val STAGE_QUEUED = "Queued"
        const val STAGE_DOWNLOADING = "Downloading"
        const val STAGE_MUXING = "Muxing"
        const val STAGE_COMPLETED = "Completed"
        const val STAGE_FAILED = "Failed"
        private const val IO_BUFFER_BYTES = 16 * 1024
        private const val PROGRESS_EMIT_INTERVAL_BYTES = 512 * 1024L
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
