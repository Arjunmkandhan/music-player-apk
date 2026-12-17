package com.example.musicplayer.data.local

// Context: Verifies Room migrations and data preservation.

import androidx.room.Room
import android.database.sqlite.SQLiteConstraintException
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.musicplayer.data.local.entity.BatchJobEntity
import com.example.musicplayer.data.local.entity.BatchJobItemEntity
import com.example.musicplayer.data.local.entity.BatchJobItemStatus
import com.example.musicplayer.data.local.entity.BatchJobKind
import com.example.musicplayer.data.local.entity.BatchJobStatus
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryState
import com.example.musicplayer.data.local.entity.MediaItemEntity
import com.example.musicplayer.data.local.entity.MediaType
import com.example.musicplayer.data.local.entity.PlaylistEntity
import com.example.musicplayer.data.local.entity.PlaybackHistoryEntity
import com.example.musicplayer.data.source.SourceProvider
import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppDatabaseMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    @get:Rule
    val migrationHelper = MigrationTestHelper(instrumentation, AppDatabase::class.java)
    private lateinit var database: AppDatabase

    @Before
    fun createDatabase() {
        database = Room.inMemoryDatabaseBuilder(
            instrumentation.targetContext,
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
    }

    @After
    fun closeDatabase() {
        if (::database.isInitialized) database.close()
    }

    @Test
    fun localSyncMigrationPreservesOrdinaryPlaylist() {
        migrationHelper.createDatabase("local-sync-migration.db", 3).apply {
            execSQL("INSERT INTO playlists (playlist_id, name, created_at) VALUES (41, 'Legacy Mix', 123)")
            AppDatabase.MIGRATION_3_4.migrate(this)
            AppDatabase.MIGRATION_4_5.migrate(this)
            AppDatabase.MIGRATION_5_6.migrate(this)
            query("SELECT name, local_sync_folder FROM playlists WHERE playlist_id = 41").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Legacy Mix", cursor.getString(0))
                assertTrue(cursor.isNull(1))
            }
            close()
        }
    }

    @Test
    fun localSyncMembershipRespectsPersistentManualEdits() = runBlocking {
        val dao = database.playlistDao()
        val media = database.mediaDao()
        val first = media.upsert(MediaItemEntity(filePath = "/Music/a.mp3", folderPath = "/Music", title = "A", artist = "", album = "", durationMs = 1000, sizeBytes = 10, dateAddedSec = 1, mediaType = MediaType.AUDIO))
        val second = media.upsert(MediaItemEntity(filePath = "/Music/b.mp3", folderPath = "/Music", title = "B", artist = "", album = "", durationMs = 1000, sizeBytes = 10, dateAddedSec = 1, mediaType = MediaType.AUDIO))
        val id = dao.createLocalSyncedPlaylist("/Music", "Music")
        assertEquals(id, dao.createLocalSyncedPlaylist("/Music", "Music"))
        dao.replaceLocalSyncedTracks(id, "/Music", listOf(first, first))
        assertEquals(listOf(first), dao.getTrackIds(id))
        assertEquals(1, dao.removeTracks(id, listOf(first)))
        dao.replaceLocalSyncedTracks(id, "/Music", listOf(first, second))
        assertEquals(listOf(second), dao.getTrackIds(id))
        // The exclusion survives media deletion and re-indexing under a different ID.
        val old = requireNotNull(media.findById(first))
        media.deleteById(first)
        val reindexed = media.upsert(old.copy(id = 0))
        dao.replaceLocalSyncedTracks(id, "/Music", listOf(reindexed, second))
        assertEquals(listOf(second), dao.getTrackIds(id))
        assertEquals(1, dao.addTracksAtEnd(id, listOf(reindexed)))
        assertTrue(dao.reorderTracks(id, listOf(reindexed, second)))
        val external = media.upsert(old.copy(id = 0, filePath = "/Other/extra.mp3", folderPath = "/Other"))
        assertEquals(1, dao.addTracksAtEnd(id, listOf(external)))
        dao.replaceLocalSyncedTracks(id, "/Music", listOf(second, reindexed))
        assertEquals(listOf(reindexed, second, external), dao.getTrackIds(id))
        assertEquals("Music (local-sync)", dao.observePlaylists().first().single().displayName)
        dao.replaceLocalSyncedTracks(id, "/Music", emptyList())
        assertEquals(listOf(external), dao.getTrackIds(id))
        dao.delete(id)
        assertNotNull(media.findById(reindexed))
        assertNotNull(media.findById(second))
        assertNotNull(media.findById(external))
    }

    @Test
    fun migrationFromV3AddsVideoDimensionsAndBackfillsPlaylistModifiedTime() {
        migrationHelper.createDatabase(MODERN_DATABASE, 3).apply {
            execSQL(
                "INSERT INTO media_items " +
                    "(media_id, file_path, folder_path, title, artist, album, duration_ms, size_bytes, date_added_sec, media_type, is_youtube_download) " +
                    "VALUES (31, '/Movies/legacy.mp4', '/Movies', 'Legacy Video', '', '', 1000, 1024, 1700000000, 'VIDEO', 0)",
            )
            execSQL("INSERT INTO playlists (playlist_id, name, created_at) VALUES (41, 'Legacy Mix', 1700000042)")

            AppDatabase.MIGRATION_3_4.migrate(this)

            query("PRAGMA table_info(media_items)").use { cursor ->
                val columns = mutableSetOf<String>()
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) columns += cursor.getString(nameIndex)
                assertTrue(columns.containsAll(setOf("video_width_px", "video_height_px", "video_metadata_attempted")))
            }
            query("SELECT video_width_px, video_height_px, video_metadata_attempted FROM media_items WHERE media_id = 31").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertTrue(cursor.isNull(0))
                assertTrue(cursor.isNull(1))
                assertEquals(0, cursor.getInt(2))
            }
            query("SELECT created_at, updated_at FROM playlists WHERE playlist_id = 41").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1700000042L, cursor.getLong(0))
                assertEquals(1700000042L, cursor.getLong(1))
            }
            close()
        }
    }

    @Test
    fun migrationFromV2CreatesIndexedHistorySnapshotTableWithoutMediaForeignKey() {
        migrationHelper.createDatabase(HISTORY_DATABASE, 2).apply {
            AppDatabase.MIGRATION_2_3.migrate(this)
            query("PRAGMA table_info(playback_history)").use { cursor ->
                val columns = mutableSetOf<String>()
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) columns += cursor.getString(nameIndex)
                assertTrue(columns.containsAll(setOf("history_id", "media_id", "file_path", "title", "artist", "album", "media_type", "played_at")))
            }
            query("PRAGMA foreign_key_list(playback_history)").use { cursor ->
                assertEquals(0, cursor.count)
            }
            query("PRAGMA index_list(playback_history)").use { cursor ->
                val indexes = mutableSetOf<String>()
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) indexes += cursor.getString(nameIndex)
                assertTrue(indexes.containsAll(setOf("index_playback_history_played_at", "index_playback_history_media_id")))
            }
            execSQL(
                "INSERT INTO playback_history (media_id, file_path, title, artist, album, media_type, played_at) " +
                    "VALUES (987, '/Music/removed.mp3', 'Saved Snapshot', 'Artist', 'Album', 'AUDIO', 1700000000000)",
            )
            query("SELECT title, media_id FROM playback_history").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Saved Snapshot", cursor.getString(0))
                assertEquals(987L, cursor.getLong(1))
            }
            close()
        }
    }

    @Test
    fun bulkAddToPlaylistIsAtomicDeduplicatedAndKeepsMediaRows() = runBlocking {
        val playlistDao = database.playlistDao()
        val mediaDao = database.mediaDao()
        val playlistId = playlistDao.create(PlaylistEntity(name = "Bulk", createdAt = 1L))
        val firstId = mediaDao.upsert(
            MediaItemEntity(
                filePath = "/Music/first.mp3",
                folderPath = "/Music",
                title = "First",
                artist = "Artist",
                album = "Album",
                durationMs = 10_000,
                sizeBytes = 100,
                dateAddedSec = 1,
                mediaType = MediaType.AUDIO,
            ),
        )
        val secondId = mediaDao.upsert(
            MediaItemEntity(
                filePath = "/Music/second.mp3",
                folderPath = "/Music",
                title = "Second",
                artist = "Artist",
                album = "Album",
                durationMs = 20_000,
                sizeBytes = 200,
                dateAddedSec = 2,
                mediaType = MediaType.AUDIO,
            ),
        )

        assertEquals(2, playlistDao.addTracksAtEnd(playlistId, listOf(firstId, secondId, firstId)))
        assertEquals(0, playlistDao.addTracksAtEnd(playlistId, listOf(secondId, firstId)))
        assertEquals(listOf(firstId, secondId), playlistDao.getTrackIds(playlistId))
        assertEquals(2, playlistDao.observeTracks(playlistId).first().size)
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM media_items").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(2, cursor.getInt(0))
        }
    }

    @Test
    fun createWithTracksPreservesSelectionOrderAndRollsBackOnMissingMedia() = runBlocking {
        val audio = MediaItemEntity(
            filePath = "/Music/track.mp3",
            folderPath = "/Music",
            title = "Track",
            artist = "",
            album = "",
            durationMs = 1000,
            sizeBytes = 100,
            dateAddedSec = 1,
            mediaType = MediaType.AUDIO,
        )
        val audioId = database.mediaDao().upsert(audio)
        val videoId = database.mediaDao().upsert(audio.copy(
            filePath = "/Movies/clip.mp4",
            folderPath = "/Movies",
            title = "Clip",
            mediaType = MediaType.VIDEO,
        ))
        val dao = database.playlistDao()
        val created = PlaylistEntity(name = "Selection", createdAt = 1)

        assertEquals(2, dao.createWithTracks(created, listOf(videoId, audioId, videoId)))
        val playlist = dao.observePlaylists().first().single()
        assertEquals(listOf(videoId, audioId), dao.getTrackIds(playlist.playlistId))

        val failure = runCatching {
            dao.createWithTracks(created.copy(name = "Failed selection"), listOf(audioId, Long.MAX_VALUE))
        }.exceptionOrNull()
        assertTrue(failure is SQLiteConstraintException)
        assertEquals(listOf("Selection"), dao.observePlaylists().first().map { it.name })
    }

    @Test
    fun playlistModifiedTimeChangesForRenameMembershipRemovalAndReorder() = runBlocking {
        val playlistDao = database.playlistDao()
        val mediaDao = database.mediaDao()
        val playlistId = playlistDao.create(PlaylistEntity(name = "Timestamped", createdAt = 1L))
        val firstId = mediaDao.upsert(
            MediaItemEntity(filePath = "/Music/a.mp3", folderPath = "/Music", title = "A", artist = "Artist", album = "Album", durationMs = 1000, sizeBytes = 100, dateAddedSec = 1, mediaType = MediaType.AUDIO),
        )
        val secondId = mediaDao.upsert(
            MediaItemEntity(filePath = "/Music/b.mp3", folderPath = "/Music", title = "B", artist = "Artist", album = "Album", durationMs = 1000, sizeBytes = 100, dateAddedSec = 1, mediaType = MediaType.AUDIO),
        )

        assertEquals(1L, playlistDao.observePlaylists().first().single().updatedAt)
        playlistDao.addTracksAtEnd(playlistId, listOf(firstId, secondId))
        val afterAdd = playlistDao.observePlaylists().first().single().updatedAt
        assertTrue(afterAdd > 1L)

        val renameTime = System.currentTimeMillis() / 1_000L
        playlistDao.rename(playlistId, "Renamed", renameTime)
        assertEquals(renameTime, playlistDao.observePlaylists().first().single().updatedAt)

        assertTrue(playlistDao.reorderTracks(playlistId, listOf(secondId, firstId)))
        val afterReorder = playlistDao.observePlaylists().first().single().updatedAt
        assertTrue(afterReorder >= renameTime)

        assertEquals(1, playlistDao.removeTracks(playlistId, listOf(firstId)))
        val afterRemove = playlistDao.observePlaylists().first().single().updatedAt
        assertTrue(afterRemove >= afterReorder)
    }

    @Test
    fun playlistArtworkPreviewReturnsFirstFourTracksInSavedOrder() = runBlocking {
        val playlistDao = database.playlistDao()
        val mediaDao = database.mediaDao()
        val playlistId = playlistDao.create(PlaylistEntity(name = "Artwork", createdAt = 1L))
        val mediaIds = (1..5).map { index ->
            mediaDao.upsert(
                MediaItemEntity(
                    filePath = "/Music/art-$index.mp3",
                    folderPath = "/Music",
                    title = "Track $index",
                    artist = "Artist",
                    album = "Album",
                    durationMs = 1000,
                    sizeBytes = 100,
                    dateAddedSec = index.toLong(),
                    mediaType = MediaType.AUDIO,
                ),
            )
        }
        playlistDao.addTracksAtEnd(playlistId, mediaIds)

        val artwork = playlistDao.observePlaylistArtwork().first()
        assertEquals(4, artwork.size)
        assertEquals(
            (1..4).map { "/Music/art-$it.mp3" },
            artwork.map { it.filePath },
        )
    }

    @Test
    fun remotePlaylistArtworkPreviewUsesOnlyDownloadedActiveEntries() = runBlocking {
        val dynamicDao = database.dynamicPlaylistDao()
        val mediaDao = database.mediaDao()
        val now = System.currentTimeMillis()
        val playlistId = dynamicDao.insertPlaylist(
            DynamicPlaylistEntity(
                provider = SourceProvider.SPOTIFY,
                remotePlaylistId = "artwork-remote",
                canonicalUrl = "https://open.spotify.com/playlist/artwork-remote",
                displayName = "Remote Artwork",
                directoryPath = "/Music/MusicPlayer2/Remote Artwork",
                orderedEnabled = true,
                dynamicSyncEnabled = false,
                createdAt = now,
                updatedAt = now,
                lastSuccessfulSyncAt = null,
            ),
        )
        val mediaIds = (1..5).map { index ->
            mediaDao.upsert(
                MediaItemEntity(
                    filePath = "/Music/remote-art-$index.mp3",
                    folderPath = "/Music",
                    title = "Remote $index",
                    artist = "Artist",
                    album = "Album",
                    durationMs = 1000,
                    sizeBytes = 100,
                    dateAddedSec = index.toLong(),
                    mediaType = MediaType.AUDIO,
                ),
            )
        }
        mediaIds.forEachIndexed { index, mediaId ->
            dynamicDao.insertEntry(
                occurrence(playlistId, "remote-art-$index", index, index, mediaId, now),
            )
        }
        dynamicDao.insertEntry(
            occurrence(playlistId, "not-downloaded", 6, 6, null, now),
        )

        val artwork = dynamicDao.observePlaylistArtwork().first()
        assertEquals(4, artwork.size)
        assertEquals(
            (1..4).map { "/Music/remote-art-$it.mp3" },
            artwork.map { it.filePath },
        )
    }

    @Test
    fun playbackHistoryDaoRecordsAndClearsSnapshots() = runBlocking {
        val dao = database.playbackHistoryDao()
        dao.recordPlayback(
            PlaybackHistoryEntity(
                mediaId = 55,
                filePath = "/Music/history.mp3",
                title = "History Song",
                artist = "Artist",
                album = "Album",
                mediaType = MediaType.AUDIO,
                playedAt = 1700000000000,
            ),
        )
        assertEquals(1, dao.observeHistory().first().size)
        dao.clearHistory()
        assertEquals(0, dao.observeHistory().first().size)
    }

    @Test
    @Throws(IOException::class)
    fun migrationFromPopulatedV1PreservesExistingLibraryAndPlaylists() {
        migrationHelper.createDatabase(LEGACY_DATABASE, 1).apply {
            execSQL(
                "INSERT INTO media_items " +
                    "(media_id, file_path, folder_path, title, artist, album, duration_ms, " +
                    "size_bytes, date_added_sec, media_type, is_youtube_download) " +
                    "VALUES (11, '/Music/legacy.mp3', '/Music', 'Legacy Song', 'Legacy Artist', " +
                    "'Legacy Album', 184000, 4096, 1700000000, 'AUDIO', 0)",
            )
            execSQL(
                "INSERT INTO playlists (playlist_id, name, created_at) " +
                    "VALUES (21, 'Existing Favorites', 1700000001)",
            )
            execSQL(
                "INSERT INTO playlist_tracks (playlist_id, media_id, position) " +
                    "VALUES (21, 11, 0)",
            )
            close()
        }

        migrationHelper.runMigrationsAndValidate(
            LEGACY_DATABASE,
            2,
            true,
            AppDatabase.MIGRATION_1_2,
        ).apply {
            query("SELECT title, artist FROM media_items WHERE media_id = 11").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Legacy Song", cursor.getString(0))
                assertEquals("Legacy Artist", cursor.getString(1))
            }
            query("SELECT name FROM playlists WHERE playlist_id = 21").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Existing Favorites", cursor.getString(0))
            }
            query(
                "SELECT media_id, position FROM playlist_tracks " +
                    "WHERE playlist_id = 21",
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(11L, cursor.getLong(0))
                assertEquals(0, cursor.getInt(1))
            }
            assertTableCount("dynamic_playlists", 0)
            assertTableCount("dynamic_playlist_entries", 0)
            assertTableCount("batch_jobs", 0)
            assertTableCount("batch_job_items", 0)
            close()
        }
    }

    @Test
    fun occurrenceRowsArchiveReorderAndJobCreationRespectTheirContracts() = runBlocking {
        val playlistDao = database.dynamicPlaylistDao()
        val jobDao = database.batchJobDao()
        val media = MediaItemEntity(
            filePath = "/Music/duplicate.mp3",
            folderPath = "/Music",
            title = "Repeated Track",
            artist = "Example Artist",
            album = "Example Album",
            durationMs = 200_000,
            sizeBytes = 2048,
            dateAddedSec = 1700000000,
            mediaType = MediaType.AUDIO,
        )
        val mediaId = database.mediaDao().upsert(media)
        val now = 1700000000L
        val playlistId = playlistDao.insertPlaylist(
            DynamicPlaylistEntity(
                provider = SourceProvider.SPOTIFY,
                remotePlaylistId = "remote-playlist-1",
                canonicalUrl = "https://open.spotify.com/playlist/remote-playlist-1",
                displayName = "Remote Playlist",
                directoryPath = "/Music/MusicPlayer2/Remote Playlist",
                orderedEnabled = true,
                dynamicSyncEnabled = false,
                createdAt = now,
                updatedAt = now,
                lastSuccessfulSyncAt = null,
            ),
        )
        val firstEntryId = playlistDao.insertEntry(
            occurrence(playlistId, "track:duplicate:0", 0, 0, mediaId, now),
        )
        val secondEntryId = playlistDao.insertEntry(
            occurrence(playlistId, "track:duplicate:1", 1, 1, mediaId, now),
        )
        val otherPlaylistId = playlistDao.insertPlaylist(
            DynamicPlaylistEntity(
                provider = SourceProvider.YOUTUBE,
                remotePlaylistId = "remote-playlist-2",
                canonicalUrl = "https://www.youtube.com/playlist?list=remote-playlist-2",
                displayName = "Another Remote Playlist",
                directoryPath = "/Music/MusicPlayer2/Another Remote Playlist",
                orderedEnabled = false,
                dynamicSyncEnabled = false,
                createdAt = now,
                updatedAt = now,
                lastSuccessfulSyncAt = null,
            ),
        )
        val otherEntryId = playlistDao.insertEntry(
            occurrence(otherPlaylistId, "other-track:0", 0, 0, null, now),
        )

        assertEquals(2, playlistDao.getActiveEntries(playlistId).size)
        assertEquals(
            listOf(firstEntryId, secondEntryId),
            playlistDao.getActiveEntryIdsInCustomOrder(playlistId),
        )
        assertFalse(playlistDao.reorderCustomEntries(playlistId, listOf(firstEntryId)))
        assertFalse(
            playlistDao.reorderCustomEntries(
                playlistId,
                listOf(firstEntryId, firstEntryId),
            ),
        )
        assertTrue(
            playlistDao.reorderCustomEntries(
                playlistId,
                listOf(secondEntryId, firstEntryId),
            ),
        )
        assertEquals(
            listOf(secondEntryId, firstEntryId),
            playlistDao.getActiveEntryIdsInCustomOrder(playlistId),
        )

        playlistDao.setEntryState(
            firstEntryId,
            DynamicPlaylistEntryState.ARCHIVED,
            now + 10,
        )
        assertEquals(1, playlistDao.getActiveEntries(playlistId).size)
        assertEquals(2, playlistDao.getEntriesIncludingArchived(playlistId).size)
        assertEquals(
            DynamicPlaylistEntryState.ARCHIVED,
            playlistDao.getEntriesIncludingArchived(playlistId).first { it.entryId == firstEntryId }.state,
        )

        val job = BatchJobEntity(
            jobId = "job-1",
            dynamicPlaylistId = playlistId,
            kind = BatchJobKind.INITIAL_IMPORT,
            status = BatchJobStatus.QUEUED,
            concurrencyLimit = 2,
            maxItemAttempts = 3,
            formatPreference = "AUDIO",
            createdAt = now,
            updatedAt = now,
            lastError = null,
        )
        val items = listOf(firstEntryId, secondEntryId).map { entryId ->
            BatchJobItemEntity(
                jobId = job.jobId,
                entryId = entryId,
                status = BatchJobItemStatus.PENDING,
                attemptCount = 0,
                lastErrorCode = null,
                lastErrorMessage = null,
                nextRetryAt = null,
                selectedVideoId = null,
                selectedVideoCanonicalUrl = null,
                formatPreference = null,
                outputMediaId = null,
                outputPath = null,
            )
        }
        assertTrue(jobDao.createJobWithItems(job, items))
        assertNotNull(jobDao.getJob(job.jobId))
        assertEquals(2, jobDao.getJobItems(job.jobId).size)

        val rejectedJob = job.copy(jobId = "job-invalid")
        assertFalse(jobDao.createJobWithItems(rejectedJob, listOf(items.first())))
        assertEquals(1, jobDao.countJobs())
        assertEquals(0, jobDao.countJobItems(rejectedJob.jobId))

        val crossPlaylistJob = job.copy(jobId = "job-cross-playlist")
        assertFalse(
            jobDao.createJobWithItems(
                crossPlaylistJob,
                listOf(items.first().copy(jobId = crossPlaylistJob.jobId, entryId = otherEntryId)),
            ),
        )
        assertEquals(1, jobDao.countJobs())

        val rollbackJob = job.copy(jobId = "job-rollback")
        assertThrows(SQLiteConstraintException::class.java) {
            runBlocking {
                jobDao.createJobWithItems(
                    rollbackJob,
                    listOf(items.first().copy(
                        jobId = rollbackJob.jobId,
                        outputMediaId = 999_999L,
                    )),
                )
            }
        }
        assertNull(jobDao.getJob(rollbackJob.jobId))
        assertEquals(1, jobDao.countJobs())

        val duplicateJob = job.copy(jobId = "job-duplicate")
        assertFalse(
            jobDao.createJobWithItems(
                duplicateJob,
                listOf(items.first().copy(jobId = duplicateJob.jobId), items.first().copy(jobId = duplicateJob.jobId)),
            ),
        )
        assertEquals(1, jobDao.countJobs())

        database.mediaDao().delete(media.copy(id = mediaId))
        val remainingEntries = playlistDao.getEntriesIncludingArchived(playlistId)
        assertTrue(remainingEntries.all { it.mediaId == null })
        assertEquals(2, remainingEntries.size)
        assertEquals(2, jobDao.getJobItems(job.jobId).size)

        playlistDao.deletePlaylist(playlistId)
        assertEquals(0, playlistDao.countEntries(playlistId))
        assertEquals(0, jobDao.countJobs())
        assertEquals(1, playlistDao.countEntries(otherPlaylistId))
    }

    private fun occurrence(
        playlistId: Long,
        key: String,
        sourcePosition: Int,
        customPosition: Int,
        mediaId: Long?,
        now: Long,
    ) = DynamicPlaylistEntryEntity(
        playlistId = playlistId,
        occurrenceKey = key,
        providerTrackId = "same-provider-track",
        duplicateOrdinal = sourcePosition,
        sourcePosition = sourcePosition,
        customPosition = customPosition,
        title = "Repeated Track",
        creator = "Example Artist",
        durationMs = 200_000,
        canonicalTrackUrl = "https://open.spotify.com/track/same-provider-track",
        matchSnapshotJson = null,
        mediaId = mediaId,
        state = DynamicPlaylistEntryState.ACTIVE,
        archivedAt = null,
        lastSeenInRemoteAt = now,
    )

    private fun androidx.sqlite.db.SupportSQLiteDatabase.assertTableCount(
        table: String,
        expected: Int,
    ) {
        query("SELECT COUNT(*) FROM `$table`").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(expected, cursor.getInt(0))
        }
    }

    companion object {
        private const val LEGACY_DATABASE = "room-v1-to-v2-migration-test"
        private const val HISTORY_DATABASE = "room-v2-to-v3-history-migration-test"
        private const val MODERN_DATABASE = "room-v3-to-v4-uiux-migration-test"
    }
}
