package com.example.musicplayer.data.local.dao

// Context: Remote playlist and occurrence persistence.

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryState
import com.example.musicplayer.data.local.entity.MediaItemEntity
import com.example.musicplayer.data.local.entity.PlaylistArtworkItem
import com.example.musicplayer.data.source.SourceProvider
import kotlinx.coroutines.flow.Flow

data class RemotePlaylistSummary(val playlistId: Long, val name: String, val trackCount: Int)

/** Persistence operations for remote playlist metadata and per-occurrence manifest rows. */
@Dao
interface DynamicPlaylistDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPlaylist(playlist: DynamicPlaylistEntity): Long

    @Update
    suspend fun updatePlaylist(playlist: DynamicPlaylistEntity)

    @Query("SELECT * FROM dynamic_playlists WHERE playlist_id = :playlistId LIMIT 1")
    suspend fun getPlaylist(playlistId: Long): DynamicPlaylistEntity?

    @Query("SELECT * FROM dynamic_playlists WHERE playlist_id = :playlistId LIMIT 1")
    fun observePlaylist(playlistId: Long): Flow<DynamicPlaylistEntity?>

    @Query(
        "SELECT * FROM dynamic_playlists " +
            "WHERE provider = :provider AND remote_playlist_id = :remotePlaylistId LIMIT 1",
    )
    suspend fun findBySource(
        provider: SourceProvider,
        remotePlaylistId: String,
    ): DynamicPlaylistEntity?

    @Query("SELECT * FROM dynamic_playlists ORDER BY created_at DESC, playlist_id DESC")
    fun observePlaylists(): Flow<List<DynamicPlaylistEntity>>

    @Query(
        "SELECT p.playlist_id AS playlistId, p.display_name AS name, COUNT(e.entry_id) AS trackCount " +
            "FROM dynamic_playlists p LEFT JOIN dynamic_playlist_entries e " +
            "ON e.playlist_id = p.playlist_id AND e.state = 'ACTIVE' " +
            "GROUP BY p.playlist_id ORDER BY p.created_at DESC, p.playlist_id DESC",
    )
    fun observePlaylistSummaries(): Flow<List<RemotePlaylistSummary>>

    @Query("SELECT * FROM dynamic_playlists ORDER BY created_at DESC, playlist_id DESC")
    suspend fun getAllPlaylists(): List<DynamicPlaylistEntity>

    @Query(
        "SELECT dynamic_playlist_entries.playlist_id AS playlistId, media_items.file_path AS filePath, " +
            "media_items.media_type AS mediaType FROM dynamic_playlist_entries " +
            "INNER JOIN media_items ON media_items.media_id = dynamic_playlist_entries.media_id " +
            "WHERE dynamic_playlist_entries.entry_id IN (" +
            "SELECT candidate.entry_id FROM dynamic_playlist_entries AS candidate " +
            "WHERE candidate.playlist_id = dynamic_playlist_entries.playlist_id " +
            "AND candidate.state = 'ACTIVE' AND candidate.media_id IS NOT NULL " +
            "ORDER BY candidate.source_position ASC, candidate.entry_id ASC LIMIT 4) " +
            "ORDER BY dynamic_playlist_entries.playlist_id ASC, dynamic_playlist_entries.source_position ASC, dynamic_playlist_entries.entry_id ASC",
    )
    fun observePlaylistArtwork(): Flow<List<PlaylistArtworkItem>>

    @Query("DELETE FROM dynamic_playlists WHERE playlist_id = :playlistId")
    suspend fun deletePlaylist(playlistId: Long)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEntry(entry: DynamicPlaylistEntryEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEntries(entries: List<DynamicPlaylistEntryEntity>)

    @Update
    suspend fun updateEntry(entry: DynamicPlaylistEntryEntity)

    @Query("SELECT * FROM dynamic_playlist_entries WHERE entry_id = :entryId LIMIT 1")
    suspend fun getEntry(entryId: Long): DynamicPlaylistEntryEntity?

    @Query(
        "SELECT * FROM dynamic_playlist_entries WHERE playlist_id = :playlistId " +
            "AND state = 'ARCHIVED' ORDER BY archived_at ASC, entry_id ASC",
    )
    suspend fun getArchivedEntries(playlistId: Long): List<DynamicPlaylistEntryEntity>

    @Query("DELETE FROM dynamic_playlist_entries WHERE playlist_id = :playlistId AND entry_id = :entryId AND state = 'ARCHIVED'")
    suspend fun deleteArchivedEntry(playlistId: Long, entryId: Long): Int

    @Query(
        "SELECT COUNT(*) FROM dynamic_playlist_entries WHERE media_id = :mediaId " +
            "AND playlist_id != :excludingPlaylistId",
    )
    suspend fun countOtherPlaylistMappings(mediaId: Long, excludingPlaylistId: Long): Int

    @Query("SELECT COUNT(*) FROM dynamic_playlist_entries WHERE media_id = :mediaId AND entry_id != :excludingEntryId")
    suspend fun countOtherOccurrenceMappings(mediaId: Long, excludingEntryId: Long): Int

    @Query("SELECT COUNT(*) FROM dynamic_playlist_entries WHERE media_id = :mediaId")
    suspend fun countAllOccurrenceMappings(mediaId: Long): Int

    @Query(
        "SELECT COUNT(*) FROM dynamic_playlist_entries WHERE media_id = :mediaId " +
            "AND playlist_id != :excludingPlaylistId AND state = 'ACTIVE'",
    )
    suspend fun countOtherActivePlaylistMappings(mediaId: Long, excludingPlaylistId: Long): Int

    @Query(
        "SELECT * FROM dynamic_playlist_entries " +
            "WHERE playlist_id = :playlistId AND state = 'ACTIVE' " +
            "ORDER BY source_position ASC, entry_id ASC",
    )
    suspend fun getActiveEntries(playlistId: Long): List<DynamicPlaylistEntryEntity>

    @Query(
        "SELECT * FROM dynamic_playlist_entries " +
            "WHERE playlist_id = :playlistId AND state = 'ACTIVE' " +
            "ORDER BY source_position ASC, entry_id ASC",
    )
    fun observeActiveEntries(playlistId: Long): Flow<List<DynamicPlaylistEntryEntity>>

    @Query(
        "SELECT * FROM dynamic_playlist_entries " +
            "WHERE playlist_id = :playlistId ORDER BY source_position ASC, entry_id ASC",
    )
    suspend fun getEntriesIncludingArchived(playlistId: Long): List<DynamicPlaylistEntryEntity>

    /** Returns one media row per active occurrence; repeated songs intentionally remain repeated. */
    @Query(
        "SELECT media_items.* FROM dynamic_playlist_entries " +
            "INNER JOIN media_items ON media_items.media_id = dynamic_playlist_entries.media_id " +
            "WHERE dynamic_playlist_entries.playlist_id = :playlistId " +
            "AND dynamic_playlist_entries.state = 'ACTIVE' " +
            "AND dynamic_playlist_entries.media_id IS NOT NULL",
    )
    suspend fun getPlayableMedia(playlistId: Long): List<MediaItemEntity>

    @Query(
        "SELECT DISTINCT media_items.* FROM dynamic_playlist_entries " +
            "INNER JOIN media_items ON media_items.media_id = dynamic_playlist_entries.media_id " +
            "WHERE dynamic_playlist_entries.playlist_id = :playlistId AND dynamic_playlist_entries.state = 'ACTIVE'",
    )
    fun observeActiveMedia(playlistId: Long): Flow<List<MediaItemEntity>>

    @Query(
        "SELECT entry_id FROM dynamic_playlist_entries " +
            "WHERE playlist_id = :playlistId AND state = 'ACTIVE' " +
            "ORDER BY custom_position ASC, entry_id ASC",
    )
    suspend fun getActiveEntryIdsInCustomOrder(playlistId: Long): List<Long>

    @Query(
        "UPDATE dynamic_playlist_entries SET state = :state, archived_at = :archivedAt " +
            "WHERE entry_id = :entryId",
    )
    suspend fun setEntryState(
        entryId: Long,
        state: DynamicPlaylistEntryState,
        archivedAt: Long?,
    )

    @Query(
        "UPDATE dynamic_playlist_entries SET last_seen_in_remote_at = :seenAt " +
            "WHERE entry_id = :entryId",
    )
    suspend fun updateLastSeen(entryId: Long, seenAt: Long)

    /** Links a published local media file to one exact remote occurrence. */
    @Query(
        "UPDATE dynamic_playlist_entries SET media_id = :mediaId " +
            "WHERE playlist_id = :playlistId AND entry_id = :entryId",
    )
    suspend fun attachMediaToEntry(playlistId: Long, entryId: Long, mediaId: Long): Int

    @Query(
        "UPDATE dynamic_playlist_entries SET custom_position = :position " +
            "WHERE playlist_id = :playlistId AND entry_id = :entryId",
    )
    suspend fun updateCustomPosition(playlistId: Long, entryId: Long, position: Int)

    /** Validates a complete, duplicate-free permutation before changing any custom positions. */
    @Transaction
    suspend fun reorderCustomEntries(playlistId: Long, orderedEntryIds: List<Long>): Boolean {
        val currentIds = getActiveEntryIdsInCustomOrder(playlistId)
        if (!isValidPlaylistOrder(currentIds, orderedEntryIds)) return false
        orderedEntryIds.forEachIndexed { index, entryId ->
            updateCustomPosition(playlistId, entryId, index)
        }
        return true
    }

    @Query(
        "UPDATE dynamic_playlists SET ordered_enabled = :orderedEnabled, " +
            "dynamic_sync_enabled = :dynamicSyncEnabled, updated_at = :updatedAt " +
            "WHERE playlist_id = :playlistId",
    )
    suspend fun updatePlaylistPreferences(
        playlistId: Long,
        orderedEnabled: Boolean,
        dynamicSyncEnabled: Boolean,
        updatedAt: Long,
    ): Int

    @Query("UPDATE dynamic_playlists SET ordered_enabled = :sourceOrder, updated_at = :now WHERE playlist_id = :playlistId")
    suspend fun updateOrderPreference(playlistId: Long, sourceOrder: Boolean, now: Long)

    @Query("UPDATE dynamic_playlists SET dynamic_sync_enabled = :enabled, updated_at = :now WHERE playlist_id = :playlistId")
    suspend fun updateSyncPreference(playlistId: Long, enabled: Boolean, now: Long)

    @Query("SELECT COUNT(*) FROM dynamic_playlists")
    suspend fun countPlaylists(): Int

    @Query("SELECT COUNT(*) FROM dynamic_playlist_entries WHERE playlist_id = :playlistId")
    suspend fun countEntries(playlistId: Long): Int
}
