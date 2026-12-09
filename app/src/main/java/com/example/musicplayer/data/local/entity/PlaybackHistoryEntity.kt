package com.example.musicplayer.data.local.entity

// Context: Persisted playback event record.

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Snapshot of a meaningful local playback start.
 *
 * This deliberately has no foreign key to media_items: deleting a file or library row must not
 * erase the user's listening history or its display metadata.
 */
@Entity(
    tableName = "playback_history",
    indices = [Index(value = ["played_at"]), Index(value = ["media_id"])],
)
data class PlaybackHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "history_id")
    val historyId: Long = 0,
    @ColumnInfo(name = "media_id")
    val mediaId: Long,
    @ColumnInfo(name = "file_path")
    val filePath: String,
    val title: String,
    val artist: String,
    val album: String,
    @ColumnInfo(name = "media_type")
    val mediaType: MediaType,
    @ColumnInfo(name = "played_at")
    val playedAt: Long,
)
