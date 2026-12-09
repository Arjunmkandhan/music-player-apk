package com.example.musicplayer.data.local.entity

// Context: Persisted per-occurrence download state and retry metadata.

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class BatchJobItemStatus {
    PENDING,
    MATCHING,
    AWAITING_SELECTION,
    QUEUED,
    DOWNLOADING,
    RETRY_WAIT,
    SUCCEEDED,
    FAILED,
    SKIPPED,
    CANCELLED,
}

/**
 * Durable state for one playlist occurrence within one job. Selected video identity is canonical
 * metadata; expiring media stream URLs must never be stored here.
 */
@Entity(
    tableName = "batch_job_items",
    foreignKeys = [
        ForeignKey(
            entity = BatchJobEntity::class,
            parentColumns = ["job_id"],
            childColumns = ["job_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = DynamicPlaylistEntryEntity::class,
            parentColumns = ["entry_id"],
            childColumns = ["entry_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MediaItemEntity::class,
            parentColumns = ["media_id"],
            childColumns = ["output_media_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["job_id", "entry_id"], unique = true),
        Index(value = ["job_id"]),
        Index(value = ["entry_id"]),
        Index(value = ["status"]),
        Index(value = ["output_media_id"]),
    ],
)
data class BatchJobItemEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "item_id")
    val itemId: Long = 0,
    @ColumnInfo(name = "job_id")
    val jobId: String,
    @ColumnInfo(name = "entry_id")
    val entryId: Long,
    val status: BatchJobItemStatus,
    @ColumnInfo(name = "attempt_count")
    val attemptCount: Int,
    @ColumnInfo(name = "last_error_code")
    val lastErrorCode: String?,
    @ColumnInfo(name = "last_error_message")
    val lastErrorMessage: String?,
    @ColumnInfo(name = "next_retry_at")
    val nextRetryAt: Long?,
    @ColumnInfo(name = "selected_video_id")
    val selectedVideoId: String?,
    @ColumnInfo(name = "selected_video_canonical_url")
    val selectedVideoCanonicalUrl: String?,
    @ColumnInfo(name = "format_preference")
    val formatPreference: String?,
    @ColumnInfo(name = "output_media_id")
    val outputMediaId: Long?,
    @ColumnInfo(name = "output_path")
    val outputPath: String?,
)
