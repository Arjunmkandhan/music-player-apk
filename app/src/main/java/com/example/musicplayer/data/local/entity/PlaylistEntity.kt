package com.example.musicplayer.data.local.entity

// Context: Persisted ordinary playlist header.

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** A user-created playlist header. Tracks and their order live in [PlaylistTrackCrossRef]. */
@Entity(
    tableName = "playlists",
    indices = [Index(value = ["name"], unique = true)],
)
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "playlist_id")
    val playlistId: Long = 0,
    val name: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at", defaultValue = "0")
    val updatedAt: Long = createdAt,
    @ColumnInfo(name = "local_sync_folder")
    val localSyncFolder: String? = null,
)

/** Stable playlist summary used by the playlist UI. */
data class PlaylistModel(
    val playlistId: Long,
    val name: String,
    val trackCount: Int,
    val createdAt: Long,
    val updatedAt: Long = createdAt,
    val localSyncFolder: String? = null,
) {
    val displayName: String get() = if (localSyncFolder != null) "$name (local-sync)" else name
}

/** First few real media items used to build a playlist artwork mosaic. */
data class PlaylistArtworkItem(
    val playlistId: Long,
    val filePath: String,
    val mediaType: MediaType,
)
