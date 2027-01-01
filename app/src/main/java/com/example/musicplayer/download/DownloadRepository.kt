package com.example.musicplayer.download

// Context: Schedules and observes single-item downloads.

import android.content.Context
import android.content.SharedPreferences
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.example.musicplayer.data.youtube.StreamKind
import com.example.musicplayer.data.youtube.YouTubeStreamOption
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapNotNull
import org.json.JSONObject

/**
 * UI-friendly snapshot of a download job tracked by WorkManager.
 */
data class DownloadItemState(
    val workId: UUID,
    val title: String,
    val formatLabel: String,
    val stage: String,
    val progressPercent: Int,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val outputPath: String?,
    val errorMessage: String?,
    val workState: WorkInfo.State,
    val canRetry: Boolean = false,
    val bytesPerSecond: Long = 0,
    val attempt: Int = 0,
)

private data class RetryPayload(
    val videoUrl: String?,
    val audioUrl: String?,
    val title: String,
    val label: String,
    val extension: String,
    val isAudioOnly: Boolean,
    val pairedAudioUrl: String?,
    val sourceVideoUrl: String? = null,
    val streamId: String? = null,
    val streamKind: StreamKind? = null,
)

/**
 * Coordinates WorkManager download requests and exposes reactive [WorkInfo] streams for the UI.
 *
 * Persists lightweight retry parameters and dismissed item IDs in [SharedPreferences] so users
 * can retry failed/cancelled downloads or delete individual history entries even across restarts.
 */
class DownloadRepository(
    private val workManager: WorkManager,
    appContext: Context,
) {
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val hiddenWorkIds = MutableStateFlow(
        prefs.getStringSet(KEY_HIDDEN_IDS, emptySet())?.toSet().orEmpty(),
    )

    /**
     * Enqueues a background download for [option] under [title].
     */
    fun enqueueDownload(
        option: YouTubeStreamOption,
        title: String,
        sourceVideoUrl: String? = null,
    ): UUID {
        val isAudioOnly = option.kind == StreamKind.AUDIO_ONLY
        val payload = RetryPayload(
            videoUrl = if (isAudioOnly) null else option.streamUrl,
            audioUrl = if (isAudioOnly) option.streamUrl else null,
            title = title,
            label = option.label,
            extension = option.extension,
            isAudioOnly = isAudioOnly,
            pairedAudioUrl = option.pairedAudioUrl,
            sourceVideoUrl = sourceVideoUrl,
            streamId = option.id,
            streamKind = option.kind,
        )
        return enqueuePayload(payload)
    }

    /** Returns the saved source and selected format needed to refresh a retryable download. */
    fun getRetryRequest(workId: UUID): DownloadRetryRequest? =
        readRetryPayload(workId)?.let { payload ->
            DownloadRetryRequest(
                sourceVideoUrl = payload.sourceVideoUrl,
                streamId = payload.streamId,
                streamKind = payload.streamKind,
                extension = payload.extension,
                title = payload.title,
                label = payload.label,
            )
        }

    /**
     * Re-enqueues a failed or cancelled download by [workId] and removes the old failed entry
     * from the visible Downloads list. Returns the new request [UUID], or `null` if unavailable.
     */
    fun retryDownload(
        workId: UUID,
        refreshedOption: YouTubeStreamOption? = null,
    ): UUID? {
        val payload = readRetryPayload(workId) ?: return null
        val retryPayload = if (payload.sourceVideoUrl != null) {
            val option = refreshedOption ?: return null
            val request = DownloadRetryRequest(
                sourceVideoUrl = payload.sourceVideoUrl,
                streamId = payload.streamId,
                streamKind = payload.streamKind,
                extension = payload.extension,
                title = payload.title,
                label = payload.label,
            )
            if (selectRetryOption(request, listOf(option)) == null) return null
            payload.withFreshOption(option)
        } else {
            payload
        }
        val newWorkId = enqueuePayload(retryPayload)
        removeRetryPayload(workId)
        hideWorkId(workId)
        return newWorkId
    }

    /**
     * Cancels [workId] if still active and permanently hides it from the Downloads tab.
     */
    fun deleteDownload(workId: UUID) {
        workManager.cancelWorkById(workId)
        removeRetryPayload(workId)
        hideWorkId(workId)
    }

    /** Observes a single download request by its [workId]. */
    fun observeDownload(workId: UUID): Flow<WorkInfo> =
        workManager.getWorkInfoByIdFlow(workId).mapNotNull { it }

    /** Reads the latest persisted WorkManager snapshot; the UI also observes the live Flow. */
    suspend fun refreshDownloads(): Int =
        workManager.getWorkInfosByTagFlow(MediaDownloadWorker.WORK_TAG).first().size

    /** Observes all visible queued, active, completed, and failed downloads ordered newest-first. */
    fun observeAllDownloads(): Flow<List<DownloadItemState>> = combine(
        workManager.getWorkInfosByTagFlow(MediaDownloadWorker.WORK_TAG),
        hiddenWorkIds,
    ) { infos, hidden ->
        infos.asSequence()
            .filterNot { it.id.toString() in hidden }
            .map { info -> info.toDownloadItemState() }
            .toList()
            .reversed()
    }

    /** Cancels an active or queued download while leaving its card visible (so user can retry/delete). */
    fun cancelDownload(workId: UUID) {
        workManager.cancelWorkById(workId)
    }

    /** Clears finished (succeeded/failed/cancelled) download history entries from WorkManager. */
    fun clearCompletedHistory() {
        workManager.pruneWork()
    }

    private fun enqueuePayload(payload: RetryPayload): UUID {
        val inputData = MediaDownloadWorker.buildInputData(
            videoUrl = payload.videoUrl,
            audioUrl = payload.audioUrl,
            title = payload.title,
            label = payload.label,
            extension = payload.extension,
            isAudioOnly = payload.isAudioOnly,
            pairedAudioUrl = payload.pairedAudioUrl,
        )

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<MediaDownloadWorker>()
            .setConstraints(constraints)
            .setInputData(inputData)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(MediaDownloadWorker.WORK_TAG)
            .addTag("$TAG_TITLE_PREFIX${payload.title.take(100)}")
            .addTag("$TAG_LABEL_PREFIX${payload.label.take(60)}")
            .build()

        saveRetryPayload(request.id, payload)
        workManager.enqueue(request)
        return request.id
    }

    private fun hideWorkId(workId: UUID) {
        val updated = hiddenWorkIds.value + workId.toString()
        hiddenWorkIds.value = updated
        prefs.edit().putStringSet(KEY_HIDDEN_IDS, updated).apply()
    }

    private fun saveRetryPayload(workId: UUID, payload: RetryPayload) {
        val json = JSONObject().apply {
            put("videoUrl", payload.videoUrl)
            put("audioUrl", payload.audioUrl)
            put("title", payload.title)
            put("label", payload.label)
            put("extension", payload.extension)
            put("isAudioOnly", payload.isAudioOnly)
            put("pairedAudioUrl", payload.pairedAudioUrl)
            put("sourceVideoUrl", payload.sourceVideoUrl)
            put("streamId", payload.streamId)
            put("streamKind", payload.streamKind?.name)
        }
        prefs.edit().putString("$KEY_RETRY_PREFIX$workId", json.toString()).apply()
    }

    private fun readRetryPayload(workId: UUID): RetryPayload? {
        val raw = prefs.getString("$KEY_RETRY_PREFIX$workId", null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            RetryPayload(
                videoUrl = json.optString("videoUrl").ifBlank { null },
                audioUrl = json.optString("audioUrl").ifBlank { null },
                title = json.optString("title", "YouTube_Media"),
                label = json.optString("label", ""),
                extension = json.optString("extension", "mp4"),
                isAudioOnly = json.optBoolean("isAudioOnly", false),
                pairedAudioUrl = json.optString("pairedAudioUrl").ifBlank { null },
                sourceVideoUrl = json.optString("sourceVideoUrl").ifBlank { null },
                streamId = json.optString("streamId").ifBlank { null },
                streamKind = json.optString("streamKind")
                    .takeIf { it.isNotBlank() }
                    ?.let { kind -> runCatching { StreamKind.valueOf(kind) }.getOrNull() },
            )
        }.getOrNull()
    }

    private fun RetryPayload.withFreshOption(option: YouTubeStreamOption): RetryPayload {
        val audioOnly = option.kind == StreamKind.AUDIO_ONLY
        return copy(
            videoUrl = if (audioOnly) null else option.streamUrl,
            audioUrl = if (audioOnly) option.streamUrl else null,
            label = option.label,
            extension = option.extension,
            isAudioOnly = audioOnly,
            pairedAudioUrl = option.pairedAudioUrl,
            streamId = option.id,
            streamKind = option.kind,
        )
    }

    private fun removeRetryPayload(workId: UUID) {
        prefs.edit().remove("$KEY_RETRY_PREFIX$workId").apply()
    }

    private fun WorkInfo.toDownloadItemState(): DownloadItemState {
        val data = if (state.isFinished) outputData else progress
        val tagTitle = tags.firstOrNull { it.startsWith(TAG_TITLE_PREFIX) }
            ?.removePrefix(TAG_TITLE_PREFIX)
        val tagLabel = tags.firstOrNull { it.startsWith(TAG_LABEL_PREFIX) }
            ?.removePrefix(TAG_LABEL_PREFIX)

        val title = data.getString(MediaDownloadWorker.KEY_TITLE) ?: tagTitle ?: "Media Download"
        val label = data.getString(MediaDownloadWorker.KEY_LABEL) ?: tagLabel.orEmpty()
        val stage = data.getString(MediaDownloadWorker.KEY_STAGE) ?: when (state) {
            WorkInfo.State.ENQUEUED -> MediaDownloadWorker.STAGE_QUEUED
            WorkInfo.State.RUNNING -> MediaDownloadWorker.STAGE_DOWNLOADING
            WorkInfo.State.SUCCEEDED -> MediaDownloadWorker.STAGE_COMPLETED
            WorkInfo.State.FAILED -> MediaDownloadWorker.STAGE_FAILED
            WorkInfo.State.CANCELLED -> "Cancelled"
            WorkInfo.State.BLOCKED -> MediaDownloadWorker.STAGE_QUEUED
        }
        val pct = data.getInt(
            MediaDownloadWorker.KEY_PROGRESS_PERCENT,
            if (state == WorkInfo.State.SUCCEEDED) 100 else 0,
        )
        val retryable = (state == WorkInfo.State.FAILED || state == WorkInfo.State.CANCELLED) &&
            prefs.contains("$KEY_RETRY_PREFIX$id")

        return DownloadItemState(
            workId = id,
            title = title,
            formatLabel = label,
            stage = stage,
            progressPercent = pct,
            bytesDownloaded = data.getLong(MediaDownloadWorker.KEY_BYTES_DOWNLOADED, 0L),
            totalBytes = data.getLong(MediaDownloadWorker.KEY_TOTAL_BYTES, 0L),
            outputPath = data.getString(MediaDownloadWorker.KEY_OUTPUT_PATH),
            errorMessage = data.getString(MediaDownloadWorker.KEY_ERROR_MESSAGE),
            workState = state,
            canRetry = retryable,
            bytesPerSecond = if (state == WorkInfo.State.RUNNING) data.getLong(MediaDownloadWorker.KEY_SPEED, 0L) else 0L,
            attempt = runAttemptCount,
        )
    }

    companion object {
        private const val TAG_TITLE_PREFIX = "title:"
        private const val TAG_LABEL_PREFIX = "label:"
        private const val PREFS_NAME = "download_state_prefs"
        private const val KEY_HIDDEN_IDS = "hidden_work_ids"
        private const val KEY_RETRY_PREFIX = "retry_"

        fun create(context: Context): DownloadRepository {
            val appCtx = context.applicationContext
            return DownloadRepository(WorkManager.getInstance(appCtx), appCtx)
        }
    }
}
