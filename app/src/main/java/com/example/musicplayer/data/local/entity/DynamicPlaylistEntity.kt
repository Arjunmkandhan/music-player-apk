package com.example.musicplayer.data.local.entity

// Context: Persisted remote playlist metadata and settings.

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.musicplayer.data.source.SourceProvider

/**
 * A locally managed public remote playlist. The dedicated directory and the two independent
 * display/sync flags belong to this playlist, not to the ordinary user-created playlist tables.
 */
@Entity(
    tableName = "dynamic_playlists",
    indices = [
        Index(value = ["provider", "remote_playlist_id"], unique = true),
        Index(value = ["directory_path"], unique = true),
    ],
)
data class DynamicPlaylistEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "playlist_id")
    val playlistId: Long = 0,
    val provider: SourceProvider,
    @ColumnInfo(name = "remote_playlist_id")
    val remotePlaylistId: String,
    @ColumnInfo(name = "canonical_url")
    val canonicalUrl: String,
    @ColumnInfo(name = "display_name")
    val displayName: String,
    @ColumnInfo(name = "directory_path")
    val directoryPath: String,
    @ColumnInfo(name = "ordered_enabled")
    val orderedEnabled: Boolean,
    @ColumnInfo(name = "dynamic_sync_enabled")
    val dynamicSyncEnabled: Boolean,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "last_successful_sync_at")
    val lastSuccessfulSyncAt: Long?,
)
