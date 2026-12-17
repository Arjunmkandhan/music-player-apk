package com.example.musicplayer.data.local.entity

// Context: Persistent manual exclusions and explicit additions for folder-backed playlists.

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey

@Entity(
    tableName = "local_sync_overrides",
    primaryKeys = ["playlist_id", "file_path"],
    foreignKeys = [ForeignKey(
        entity = PlaylistEntity::class,
        parentColumns = ["playlist_id"],
        childColumns = ["playlist_id"],
        onDelete = ForeignKey.CASCADE,
    )],
)
data class LocalSyncOverrideEntity(
    @ColumnInfo(name = "playlist_id") val playlistId: Long,
    @ColumnInfo(name = "file_path") val filePath: String,
    val excluded: Boolean,
)
