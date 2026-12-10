package com.example.musicplayer.data.local.dao

// Context: Durable batch job and item state transitions in Room.

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.musicplayer.data.local.entity.BatchJobEntity
import com.example.musicplayer.data.local.entity.BatchJobItemEntity
import com.example.musicplayer.data.local.entity.BatchJobStatus
import com.example.musicplayer.data.local.entity.BatchJobItemStatus
import kotlinx.coroutines.flow.Flow

/** Durable batch job/item storage. Room remains authoritative across process restarts. */
@Dao
interface BatchJobDao {

    @Query("UPDATE batch_job_items SET output_path = :path WHERE item_id = :id")
    suspend fun updateStoredOutputPath(id: Long, path: String)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertJob(job: BatchJobEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertJobItems(items: List<BatchJobItemEntity>)

    /**
     * Creates the parent and all child items atomically. Invalid ownership, duplicate occurrence
     * references, or unsafe limits are rejected before any row is inserted.
     */
    @Transaction
    suspend fun createJobWithItems(
        job: BatchJobEntity,
        items: List<BatchJobItemEntity>,
    ): Boolean {
        if (items.isEmpty()) return false
        if (job.concurrencyLimit !in 1..5 || job.maxItemAttempts !in 1..10) return false
        if (items.any { it.jobId != job.jobId }) return false
        if (items.map { it.entryId }.distinct().size != items.size) return false
        if (countEntriesBelongingToPlaylist(job.dynamicPlaylistId, items.map { it.entryId }) != items.size) {
            return false
        }

        insertJob(job)
        insertJobItems(items)
        return true
    }

    @Query("SELECT * FROM batch_jobs WHERE job_id = :jobId LIMIT 1")
    suspend fun getJob(jobId: String): BatchJobEntity?

    @Query(
        "SELECT * FROM batch_jobs WHERE dynamic_playlist_id = :playlistId AND kind = :kind " +
            "ORDER BY created_at DESC LIMIT 1",
    )
    suspend fun findLatestJob(
        playlistId: Long,
        kind: com.example.musicplayer.data.local.entity.BatchJobKind,
    ): BatchJobEntity?

    @Query(
        "SELECT * FROM batch_jobs WHERE dynamic_playlist_id = :playlistId " +
            "AND status IN ('QUEUED', 'RUNNING', 'PAUSED_RATE_LIMITED') " +
            "ORDER BY created_at DESC LIMIT 1",
    )
    suspend fun findActiveJob(playlistId: Long): BatchJobEntity?

    @Query("SELECT * FROM batch_jobs WHERE status IN (:statuses) ORDER BY created_at ASC")
    suspend fun getJobsInStates(statuses: List<BatchJobStatus>): List<BatchJobEntity>

    @Query("SELECT * FROM batch_jobs ORDER BY created_at DESC, job_id ASC")
    fun observeJobs(): Flow<List<BatchJobEntity>>

    @Query("SELECT * FROM batch_job_items WHERE job_id = :jobId ORDER BY item_id ASC")
    suspend fun getJobItems(jobId: String): List<BatchJobItemEntity>

    @Query("SELECT * FROM batch_job_items WHERE job_id = :jobId ORDER BY item_id ASC")
    fun observeJobItems(jobId: String): Flow<List<BatchJobItemEntity>>

    @Query(
        "SELECT items.* FROM batch_job_items items JOIN batch_jobs jobs ON items.job_id = jobs.job_id " +
            "WHERE jobs.dynamic_playlist_id = :playlistId ORDER BY jobs.created_at DESC, items.item_id DESC",
    )
    suspend fun getPlaylistItemsNewestFirst(playlistId: Long): List<BatchJobItemEntity>

    @Query(
        "SELECT items.* FROM batch_job_items items JOIN batch_jobs jobs ON items.job_id = jobs.job_id " +
            "WHERE jobs.dynamic_playlist_id = :playlistId ORDER BY jobs.created_at DESC, items.item_id DESC",
    )
    fun observePlaylistItemsNewestFirst(playlistId: Long): Flow<List<BatchJobItemEntity>>

    @Query("SELECT * FROM batch_job_items WHERE job_id = :jobId AND entry_id = :entryId LIMIT 1")
    suspend fun getJobItem(jobId: String, entryId: Long): BatchJobItemEntity?

    @Query(
        "UPDATE batch_jobs SET status = :status, updated_at = :updatedAt, last_error = :lastError " +
            "WHERE job_id = :jobId AND (status != 'CANCELLED' OR :status = 'CANCELLED')",
    )
    suspend fun updateJobStatus(
        jobId: String,
        status: BatchJobStatus,
        updatedAt: Long,
        lastError: String?,
    )

    /**
     * Atomically cancels only a still-active job. This prevents a late cancel tap from
     * overwriting a worker's already-committed COMPLETED/FAILED terminal state.
     */
    @Transaction
    suspend fun cancelJobIfActive(jobId: String, updatedAt: Long): Boolean {
        val job = getJob(jobId) ?: return false
        if (job.status == BatchJobStatus.CANCELLED ||
            job.status == BatchJobStatus.COMPLETED ||
            job.status == BatchJobStatus.COMPLETED_WITH_ERRORS ||
            job.status == BatchJobStatus.FAILED
        ) {
            return false
        }
        cancelNonTerminalItems(jobId)
        updateJobStatus(jobId, BatchJobStatus.CANCELLED, updatedAt, null)
        return true
    }

    @Query(
        "UPDATE batch_job_items SET status = :status, attempt_count = :attemptCount, " +
            "last_error_code = :errorCode, last_error_message = :errorMessage, " +
            "next_retry_at = :nextRetryAt WHERE item_id = :itemId AND EXISTS (" +
            "SELECT 1 FROM batch_jobs WHERE batch_jobs.job_id = batch_job_items.job_id " +
            "AND batch_jobs.status != 'CANCELLED')",
    )
    suspend fun updateItemProgress(
        itemId: Long,
        status: BatchJobItemStatus,
        attemptCount: Int,
        errorCode: String?,
        errorMessage: String?,
        nextRetryAt: Long?,
    )

    @Query(
        "SELECT COUNT(*) FROM dynamic_playlist_entries " +
            "WHERE playlist_id = :playlistId AND entry_id IN (:entryIds)",
    )
    suspend fun countEntriesBelongingToPlaylist(playlistId: Long, entryIds: List<Long>): Int

    /**
     * Records a published output only when the job and occurrence belong to the same playlist.
     * The caller wraps this with media insertion and occurrence mapping in one Room transaction.
     */
    @Query(
        "UPDATE batch_job_items SET output_media_id = :outputMediaId, output_path = :outputPath " +
            "WHERE job_id = :jobId AND entry_id = :entryId AND EXISTS (" +
            "SELECT 1 FROM batch_jobs " +
            "JOIN dynamic_playlist_entries ON dynamic_playlist_entries.entry_id = batch_job_items.entry_id " +
            "WHERE batch_jobs.job_id = batch_job_items.job_id " +
            "AND batch_jobs.dynamic_playlist_id = dynamic_playlist_entries.playlist_id " +
            "AND batch_jobs.status != 'CANCELLED')",
    )
    suspend fun recordItemOutput(
        jobId: String,
        entryId: Long,
        outputMediaId: Long,
        outputPath: String,
    ): Int

    @Query(
        "UPDATE batch_job_items SET selected_video_id = :videoId, " +
            "selected_video_canonical_url = :canonicalUrl, status = :status, " +
            "last_error_code = NULL, last_error_message = NULL, next_retry_at = NULL " +
            "WHERE item_id = :itemId AND EXISTS (" +
            "SELECT 1 FROM batch_jobs WHERE batch_jobs.job_id = batch_job_items.job_id " +
            "AND batch_jobs.status != 'CANCELLED')",
    )
    suspend fun setItemSelection(
        itemId: Long,
        videoId: String,
        canonicalUrl: String,
        status: BatchJobItemStatus,
    )

    @Query(
        "UPDATE batch_job_items SET status = 'CANCELLED', next_retry_at = NULL " +
            "WHERE job_id = :jobId AND status NOT IN ('SUCCEEDED', 'FAILED', 'SKIPPED', 'CANCELLED')",
    )
    suspend fun cancelNonTerminalItems(jobId: String)

    /** Resume only rate-limited items; transient retry deadlines must remain intact. */
    @Query(
        "UPDATE batch_job_items SET status = 'QUEUED', last_error_code = NULL, " +
            "last_error_message = NULL, next_retry_at = NULL " +
            "WHERE job_id = :jobId AND status = 'RETRY_WAIT' AND last_error_code = 'RATE_LIMITED'",
    )
    suspend fun resumeRateLimitedItems(jobId: String): Int

    /** Retry only failed items; successful and manual-match items are left untouched. */
    @Query(
        "UPDATE batch_job_items SET status = 'QUEUED', attempt_count = 0, " +
            "last_error_code = NULL, last_error_message = NULL, next_retry_at = NULL " +
            "WHERE job_id = :jobId AND status = 'FAILED'",
    )
    suspend fun resetFailedItemsForRetry(jobId: String): Int

    /** User-requested job restart resets only unfinished/failed work; successful outputs stay done. */
    @Query(
        "UPDATE batch_job_items SET status = 'QUEUED', attempt_count = 0, " +
            "last_error_code = NULL, last_error_message = NULL, next_retry_at = NULL " +
            "WHERE job_id = :jobId AND status != 'SUCCEEDED'",
    )
    suspend fun resetItemsForJobRestart(jobId: String)

    /** Retry only entries whose local media was found missing or unreadable. */
    @Query(
        "UPDATE batch_job_items SET status = 'QUEUED', attempt_count = 0, " +
            "last_error_code = NULL, last_error_message = NULL, next_retry_at = NULL " +
            "WHERE job_id = :jobId AND entry_id IN (:entryIds) AND status != 'SUCCEEDED'",
    )
    suspend fun resetItemsForRetry(jobId: String, entryIds: List<Long>)

    @Query(
        "UPDATE batch_job_items SET status = 'QUEUED', next_retry_at = NULL " +
            "WHERE job_id = :jobId AND status = 'DOWNLOADING'",
    )
    suspend fun recoverInterruptedItems(jobId: String)

    @Query(
        "UPDATE batch_job_items SET status = 'PENDING', " +
            "attempt_count = CASE WHEN attempt_count > 0 THEN attempt_count - 1 ELSE 0 END " +
            "WHERE job_id = :jobId AND status = 'MATCHING'",
    )
    suspend fun recoverInterruptedMatches(jobId: String)

    /** Releases a claimed item after cancellation without overwriting an explicit CANCELLED state. */
    @Query(
        "UPDATE batch_job_items SET status = CASE " +
            "WHEN status = 'DOWNLOADING' THEN 'QUEUED' " +
            "WHEN status = 'MATCHING' THEN 'PENDING' ELSE status END, " +
            "attempt_count = CASE WHEN status = 'MATCHING' AND attempt_count > 0 " +
            "THEN attempt_count - 1 ELSE attempt_count END WHERE item_id = :itemId",
    )
    suspend fun releaseItemAfterCancellation(itemId: Long)

    @Query(
        "UPDATE batch_job_items SET status = 'DOWNLOADING', attempt_count = attempt_count + 1, " +
            "last_error_code = NULL, last_error_message = NULL, next_retry_at = NULL " +
            "WHERE item_id = :itemId " +
            "AND status IN ('PENDING', 'QUEUED', 'RETRY_WAIT') " +
            "AND (next_retry_at IS NULL OR next_retry_at <= :now)",
    )
    suspend fun claimItem(itemId: Long, now: Long): Int

    @Query("SELECT * FROM batch_jobs ORDER BY created_at ASC")
    suspend fun getAllJobs(): List<BatchJobEntity>

    @Query("SELECT * FROM batch_job_items ORDER BY item_id ASC")
    suspend fun getAllJobItems(): List<BatchJobItemEntity>

    @Query(
        "SELECT COUNT(*) FROM batch_job_items items " +
            "INNER JOIN batch_jobs jobs ON jobs.job_id = items.job_id " +
            "INNER JOIN dynamic_playlist_entries entries ON entries.entry_id = items.entry_id " +
            "WHERE jobs.dynamic_playlist_id = :playlistId AND jobs.dynamic_playlist_id != entries.playlist_id",
    )
    suspend fun countMismatchedJobEntryMappings(playlistId: Long): Int

    @Query("SELECT COUNT(*) FROM batch_job_items WHERE output_media_id = :mediaId")
    suspend fun countBatchOutputReferences(mediaId: Long): Int

    @Query(
        "SELECT COUNT(*) FROM batch_job_items WHERE output_media_id = :mediaId AND entry_id != :excludingEntryId",
    )
    suspend fun countOtherBatchOutputReferences(mediaId: Long, excludingEntryId: Long): Int

    @Query(
        "SELECT EXISTS(SELECT 1 FROM batch_job_items items " +
            "INNER JOIN batch_jobs jobs ON jobs.job_id = items.job_id " +
            "WHERE items.entry_id = :entryId AND jobs.status IN ('QUEUED', 'RUNNING', 'PAUSED_RATE_LIMITED'))",
    )
    suspend fun isEntryInActiveJob(entryId: Long): Boolean

    @Query("SELECT COUNT(*) FROM batch_jobs")
    suspend fun countJobs(): Int

    @Query("SELECT COUNT(*) FROM batch_job_items WHERE job_id = :jobId")
    suspend fun countJobItems(jobId: String): Int
}
