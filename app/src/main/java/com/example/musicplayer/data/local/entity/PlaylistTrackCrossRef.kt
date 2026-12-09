package com.example.musicplayer.data.local.entity

// Context: Playlist membership and position join record.

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * Joins a playlist to a media item. [position] is zero-based and intentionally not unique so a
 * reorder can be persisted safely in one transaction without temporary sentinel positions.
 */
@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlist_id", "media_id"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["playlist_id"],
            childColumns = ["playlist_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MediaItemEntity::class,
            parentColumns = ["media_id"],
            childColumns = ["media_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["playlist_id"]), Index(value = ["media_id"])],
)
data class PlaylistTrackCrossRef(
    @ColumnInfo(name = "playlist_id")
    val playlistId: Long,
    @ColumnInfo(name = "media_id")
    val mediaId: Long,
    val position: Int,
)
