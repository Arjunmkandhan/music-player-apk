package com.example.musicplayer.data.local.entity

// Context: Persisted source occurrence and local media association.

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Visibility of one remote playlist occurrence. Archiving never deletes its local media file. */
enum class DynamicPlaylistEntryState {
    ACTIVE,
    ARCHIVED,
}

/**
 * One row per remote occurrence, not per unique song. Two occurrences may reference the same
 * media row while retaining independent source/custom positions and archive state.
 */
@Entity(
    tableName = "dynamic_playlist_entries",
    foreignKeys = [
        ForeignKey(
            entity = DynamicPlaylistEntity::class,
            parentColumns = ["playlist_id"],
            childColumns = ["playlist_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MediaItemEntity::class,
            parentColumns = ["media_id"],
            childColumns = ["media_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["playlist_id", "occurrence_key"], unique = true),
        Index(value = ["playlist_id", "source_position"]),
        Index(value = ["playlist_id", "custom_position"]),
        Index(value = ["media_id"]),
        Index(value = ["state"]),
    ],
)
data class DynamicPlaylistEntryEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "entry_id")
    val entryId: Long = 0,
    @ColumnInfo(name = "playlist_id")
    val playlistId: Long,
    @ColumnInfo(name = "occurrence_key")
    val occurrenceKey: String,
    @ColumnInfo(name = "provider_track_id")
    val providerTrackId: String?,
    @ColumnInfo(name = "duplicate_ordinal")
    val duplicateOrdinal: Int,
    @ColumnInfo(name = "source_position")
    val sourcePosition: Int,
    @ColumnInfo(name = "custom_position")
    val customPosition: Int,
    val title: String,
    val creator: String?,
    @ColumnInfo(name = "duration_ms")
    val durationMs: Long?,
    @ColumnInfo(name = "canonical_track_url")
    val canonicalTrackUrl: String?,
    @ColumnInfo(name = "match_snapshot_json")
    val matchSnapshotJson: String?,
    @ColumnInfo(name = "media_id")
    val mediaId: Long?,
    val state: DynamicPlaylistEntryState,
    @ColumnInfo(name = "archived_at")
    val archivedAt: Long?,
    @ColumnInfo(name = "last_seen_in_remote_at")
    val lastSeenInRemoteAt: Long,
)
