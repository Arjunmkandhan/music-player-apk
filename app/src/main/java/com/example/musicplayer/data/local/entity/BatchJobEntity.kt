package com.example.musicplayer.data.local.entity

// Context: Persisted parent record for a batch download job.

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class BatchJobKind {
    INITIAL_IMPORT,
    SYNC_ADDITIONS,
}

enum class BatchJobStatus {
    QUEUED,
    RUNNING,
    PAUSED_RATE_LIMITED,
    COMPLETED,
    COMPLETED_WITH_ERRORS,
    FAILED,
    CANCELLED,
}

/** Durable parent record for one initial-import or explicit-sync batch. */
@Entity(
    tableName = "batch_jobs",
    foreignKeys = [
        ForeignKey(
            entity = DynamicPlaylistEntity::class,
            parentColumns = ["playlist_id"],
            childColumns = ["dynamic_playlist_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["dynamic_playlist_id"]),
        Index(value = ["status"]),
    ],
)
data class BatchJobEntity(
    @PrimaryKey
    @ColumnInfo(name = "job_id")
    val jobId: String,
    @ColumnInfo(name = "dynamic_playlist_id")
    val dynamicPlaylistId: Long,
    val kind: BatchJobKind,
    val status: BatchJobStatus,
    @ColumnInfo(name = "concurrency_limit")
    val concurrencyLimit: Int,
    @ColumnInfo(name = "max_item_attempts")
    val maxItemAttempts: Int,
    @ColumnInfo(name = "format_preference")
    val formatPreference: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "last_error")
    val lastError: String?,
)
