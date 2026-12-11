package com.example.musicplayer.download

// Context: Verifies explicit remote manifest reconciliation.

import com.example.musicplayer.writeRemoteAudioFixture
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.musicplayer.data.local.AppDatabase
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
import com.example.musicplayer.data.source.ManifestCompleteness
import com.example.musicplayer.data.source.ManifestIncompleteReason
import com.example.musicplayer.data.source.PlaylistManifest
import com.example.musicplayer.data.source.PlaylistMetadata
import com.example.musicplayer.data.source.PlaylistParseResult
import com.example.musicplayer.data.source.PlaylistSourceParser
import com.example.musicplayer.data.source.SourceUrlClassification
import com.example.musicplayer.data.source.PlaylistSourceIdentity
import com.example.musicplayer.data.source.PlaylistTrackOccurrence
import com.example.musicplayer.data.source.SourceProvider
import kotlinx.coroutines.runBlocking
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DynamicPlaylistSyncReconciliationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: AppDatabase
    private lateinit var repository: BatchJobRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = BatchJobRepository(context, database)
    }

    @After
    fun tearDown() {
        if (::database.isInitialized) database.close()
    }

    @Test
    fun completeManifestAddsReordersReactivatesAndArchivesAtomically() = runBlocking {
        val now = System.currentTimeMillis()
        val playlistId = database.dynamicPlaylistDao().insertPlaylist(
            DynamicPlaylistEntity(
                provider = SourceProvider.YOUTUBE,
                remotePlaylistId = "PL-sync-test",
                canonicalUrl = "https://www.youtube.com/playlist?list=PL-sync-test",
                displayName = "Before sync",
                directoryPath = context.cacheDir.absolutePath,
                orderedEnabled = true,
                dynamicSyncEnabled = true,
                createdAt = now,
                updatedAt = now,
                lastSuccessfulSyncAt = null,
            ),
        )
        val retainedFile = File(context.cacheDir, "retained-$now.m4a").apply {
            writeRemoteAudioFixture()
        }
        val retainedMediaId = database.mediaDao().upsert(
            MediaItemEntity(
                filePath = retainedFile.absolutePath,
                folderPath = context.cacheDir.absolutePath,
                title = "Re-added track",
                artist = "Artist",
                album = "Album",
                durationMs = 1000,
                sizeBytes = retainedFile.length(),
                dateAddedSec = now / 1000,
                mediaType = MediaType.AUDIO,
            ),
        )
        val keptId = insertEntry(playlistId, "youtube:PL-sync-test:track:kept", 0, 0, "Kept")
        val removedId = insertEntry(playlistId, "youtube:PL-sync-test:track:removed", 1, 2, "Removed")
        val archivedId = insertEntry(
            playlistId,
            "youtube:PL-sync-test:track:restored",
            2,
            2,
            "Restored",
            mediaId = retainedMediaId,
            state = DynamicPlaylistEntryState.ARCHIVED,
            archivedAt = now - 1000,
        )

        val commit = repository.reconcileSyncManifest(
            playlistId,
            manifest(
                track("youtube:PL-sync-test:track:restored", 0, "Restored again"),
                track("youtube:PL-sync-test:track:kept", 1, "Kept updated"),
                track("youtube:PL-sync-test:track:new", 2, "New track"),
            ),
        )

        assertEquals(1, commit.addedOccurrences)
        assertEquals(1, commit.reactivatedOccurrences)
        assertEquals(1, commit.archivedOccurrences)
        val entries = database.dynamicPlaylistDao().getEntriesIncludingArchived(playlistId).associateBy { it.entryId }
        assertEquals(DynamicPlaylistEntryState.ACTIVE, entries[keptId]?.state)
        assertEquals(1, entries[keptId]?.sourcePosition)
        assertEquals("Kept updated", entries[keptId]?.title)
        assertEquals(DynamicPlaylistEntryState.ARCHIVED, entries[removedId]?.state)
        assertEquals(DynamicPlaylistEntryState.ACTIVE, entries[archivedId]?.state)
        assertEquals(0, entries[archivedId]?.sourcePosition)
        assertEquals(2, entries[archivedId]?.customPosition)
        assertEquals(retainedMediaId, entries[archivedId]?.mediaId)

        val job = commit.downloadJob
        assertNotNull(job)
        assertEquals(com.example.musicplayer.data.local.entity.BatchJobKind.SYNC_ADDITIONS, job?.kind)
        val jobItems = database.batchJobDao().getJobItems(job!!.jobId)
        assertEquals(2, jobItems.size)
        val addedEntry = entries.values.single { it.occurrenceKey == "youtube:PL-sync-test:track:new" }
        assertEquals(setOf(keptId, addedEntry.entryId), jobItems.map { it.entryId }.toSet())
        retainedFile.delete()
        assertEquals(3, addedEntry.customPosition)
        assertEquals("After sync", database.dynamicPlaylistDao().getPlaylist(playlistId)?.displayName)
        assertNotNull(database.dynamicPlaylistDao().getPlaylist(playlistId)?.lastSuccessfulSyncAt)
    }

    @Test
    fun incompleteManifestAddsAvailableTracksWithoutArchivingMissingEntries() = runBlocking {
        val now = System.currentTimeMillis()
        val playlistId = database.dynamicPlaylistDao().insertPlaylist(
            DynamicPlaylistEntity(
                provider = SourceProvider.YOUTUBE,
                remotePlaylistId = "PL-incomplete",
                canonicalUrl = "https://www.youtube.com/playlist?list=PL-incomplete",
                displayName = "Protected",
                directoryPath = context.cacheDir.absolutePath,
                orderedEnabled = true,
                dynamicSyncEnabled = true,
                createdAt = now,
                updatedAt = now,
                lastSuccessfulSyncAt = null,
            ),
        )
        val existingId = insertEntry(playlistId, "youtube:PL-incomplete:track:existing", 0, 0, "Existing")
        val omittedId = insertEntry(playlistId, "youtube:PL-incomplete:track:omitted", 1, 1, "Omitted")
        val commit = repository.reconcileSyncManifest(
            playlistId,
            manifest(
                track("youtube:PL-incomplete:track:existing", 0, "Updated existing"),
                track("youtube:PL-incomplete:track:new", 1, "New track"),
                playlistId = "PL-incomplete",
                completeness = ManifestCompleteness.INCOMPLETE,
            ),
        )
        val entries = database.dynamicPlaylistDao().getEntriesIncludingArchived(playlistId).associateBy { it.entryId }
        assertEquals(1, commit.addedOccurrences)
        assertEquals(0, commit.archivedOccurrences)
        assertTrue(commit.archivalSkipped)
        assertEquals(DynamicPlaylistEntryState.ACTIVE, entries[existingId]?.state)
        assertEquals("Updated existing", entries[existingId]?.title)
        assertEquals(DynamicPlaylistEntryState.ACTIVE, entries[omittedId]?.state)
        assertNull(database.dynamicPlaylistDao().getPlaylist(playlistId)?.lastSuccessfulSyncAt)
        assertEquals(1, database.batchJobDao().countJobs())
    }

    @Test
    fun incompleteProviderResponseUsesAdditiveOnlySync() = runBlocking {
        val now = System.currentTimeMillis()
        val playlistId = database.dynamicPlaylistDao().insertPlaylist(
            DynamicPlaylistEntity(
                provider = SourceProvider.YOUTUBE,
                remotePlaylistId = "PL-provider-incomplete",
                canonicalUrl = "https://www.youtube.com/playlist?list=PL-provider-incomplete",
                displayName = "Protected provider playlist",
                directoryPath = context.cacheDir.absolutePath,
                orderedEnabled = true,
                dynamicSyncEnabled = true,
                createdAt = now,
                updatedAt = now,
                lastSuccessfulSyncAt = null,
            ),
        )
        insertEntry(
            playlistId,
            "youtube:PL-provider-incomplete:track:existing",
            0,
            0,
            "Existing",
        )
        val omittedId = insertEntry(playlistId, "youtube:PL-provider-incomplete:track:omitted", 1, 1, "Omitted")
        val previousJob = BatchJobEntity(
            jobId = "original-import",
            dynamicPlaylistId = playlistId,
            kind = BatchJobKind.INITIAL_IMPORT,
            status = BatchJobStatus.COMPLETED_WITH_ERRORS,
            concurrencyLimit = 1,
            maxItemAttempts = 2,
            formatPreference = "mp4",
            createdAt = now,
            updatedAt = now,
            lastError = null,
        )
        val waiting = BatchJobItemEntity(
            jobId = previousJob.jobId,
            entryId = omittedId,
            status = BatchJobItemStatus.AWAITING_SELECTION,
            attemptCount = 0,
            lastErrorCode = "MATCH_REVIEW_REQUIRED",
            lastErrorMessage = "Choose a match.",
            nextRetryAt = null,
            selectedVideoId = null,
            selectedVideoCanonicalUrl = null,
            formatPreference = null,
            outputMediaId = null,
            outputPath = null,
        )
        assertTrue(database.batchJobDao().createJobWithItems(previousJob, listOf(waiting)))
        val phases = mutableListOf<DynamicPlaylistSyncPhase>()
        val incompleteParser = object : PlaylistSourceParser {
            override val provider = SourceProvider.YOUTUBE

            override suspend fun parse(source: SourceUrlClassification.Playlist) =
                PlaylistParseResult.Incomplete(
                    manifest(
                        track("youtube:PL-provider-incomplete:track:existing", 0, "Must not replace"),
                        playlistId = "PL-provider-incomplete",
                        completeness = ManifestCompleteness.INCOMPLETE,
                    ),
                    ManifestIncompleteReason.DECLARED_COUNT_MISMATCH,
                )
        }
        val syncRepository = DynamicPlaylistSyncRepository(database, repository, listOf(incompleteParser))

        val result = syncRepository.sync(playlistId) { phases += it }

        assertTrue(result is DynamicPlaylistSyncResult.Success)
        assertEquals(
            listOf(
                DynamicPlaylistSyncPhase.CHECKING_LOCAL_STATE,
                DynamicPlaylistSyncPhase.FETCHING_MANIFEST,
                DynamicPlaylistSyncPhase.VALIDATING_MANIFEST,
                DynamicPlaylistSyncPhase.RECONCILING,
                DynamicPlaylistSyncPhase.ENQUEUING_DOWNLOADS,
                DynamicPlaylistSyncPhase.SUCCEEDED,
            ),
            phases,
        )
        val entries = database.dynamicPlaylistDao().getEntriesIncludingArchived(playlistId)
        assertEquals(DynamicPlaylistEntryState.ACTIVE, entries.single { it.entryId == omittedId }.state)
        assertEquals("Must not replace", entries.single { it.occurrenceKey.endsWith("existing") }.title)
        assertNull(database.dynamicPlaylistDao().getPlaylist(playlistId)?.lastSuccessfulSyncAt)
        assertEquals(2, database.batchJobDao().countJobs())
        val syncJob = (result as DynamicPlaylistSyncResult.Success).commit.downloadJob!!
        assertEquals("mp4", syncJob.formatPreference)
        assertEquals(1, syncJob.concurrencyLimit)
        assertEquals(2, syncJob.maxItemAttempts)
        val syncItem = database.batchJobDao().getJobItems(syncJob.jobId).single()
        assertEquals(entries.single { it.occurrenceKey.endsWith("existing") }.entryId, syncItem.entryId)
        val visibleItems = database.batchJobDao().getPlaylistItemsNewestFirst(playlistId).distinctBy { it.entryId }
        assertEquals(BatchJobItemStatus.AWAITING_SELECTION, visibleItems.single { it.entryId == omittedId }.status)
    }

    private suspend fun insertEntry(
        playlistId: Long,
        key: String,
        sourcePosition: Int,
        customPosition: Int,
        title: String,
        mediaId: Long? = null,
        state: DynamicPlaylistEntryState = DynamicPlaylistEntryState.ACTIVE,
        archivedAt: Long? = null,
    ): Long = database.dynamicPlaylistDao().insertEntry(
        DynamicPlaylistEntryEntity(
            playlistId = playlistId,
            occurrenceKey = key,
            providerTrackId = key.substringAfterLast(':'),
            duplicateOrdinal = 0,
            sourcePosition = sourcePosition,
            customPosition = customPosition,
            title = title,
            creator = "Artist",
            durationMs = 1000,
            canonicalTrackUrl = "https://www.youtube.com/watch?v=abcdefghijk",
            matchSnapshotJson = null,
            mediaId = mediaId,
            state = state,
            archivedAt = archivedAt,
            lastSeenInRemoteAt = System.currentTimeMillis(),
        ),
    )

    private fun track(key: String, position: Int, title: String) = PlaylistTrackOccurrence(
        occurrenceKey = key,
        sourcePosition = position,
        providerTrackId = key.substringAfterLast(':'),
        title = title,
        creator = "Artist",
        durationMs = 1000,
        canonicalTrackUrl = "https://www.youtube.com/watch?v=abcdefghijk",
    )

    private fun manifest(
        vararg tracks: PlaylistTrackOccurrence,
        playlistId: String = "PL-sync-test",
        completeness: ManifestCompleteness = ManifestCompleteness.COMPLETE,
    ) = PlaylistManifest(
        identity = PlaylistSourceIdentity(
            provider = SourceProvider.YOUTUBE,
            playlistId = playlistId,
            canonicalUrl = "https://www.youtube.com/playlist?list=$playlistId",
        ),
        metadata = PlaylistMetadata("After sync", "Creator", null),
        tracks = tracks.toList(),
        declaredTrackCount = tracks.size,
        observedTrackCount = tracks.size,
        paginationComplete = completeness == ManifestCompleteness.COMPLETE,
        completeness = completeness,
    )
}
