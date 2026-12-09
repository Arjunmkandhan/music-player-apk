package com.example.musicplayer.download

// Context: Verifies durable batch DAO state transitions.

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
import com.example.musicplayer.data.source.SourceProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BatchJobDaoStateTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var database: AppDatabase

    @Before
    fun createDatabase() {
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun closeDatabase() {
        if (::database.isInitialized) database.close()
    }

    @Test
    fun claimsAreExclusiveAndInterruptedItemsCanResume() = runBlocking {
        val now = System.currentTimeMillis()
        val playlistId = database.dynamicPlaylistDao().insertPlaylist(
            DynamicPlaylistEntity(
                provider = SourceProvider.YOUTUBE,
                remotePlaylistId = "PL-state-test",
                canonicalUrl = "https://www.youtube.com/playlist?list=PL-state-test",
                displayName = "State Test",
                directoryPath = context.cacheDir.absolutePath,
                orderedEnabled = true,
                dynamicSyncEnabled = false,
                createdAt = now,
                updatedAt = now,
                lastSuccessfulSyncAt = null,
            ),
        )
        val entryId = database.dynamicPlaylistDao().insertEntry(
            DynamicPlaylistEntryEntity(
                playlistId = playlistId,
                occurrenceKey = "youtube:PL-state-test:track:0",
                providerTrackId = "track",
                duplicateOrdinal = 0,
                sourcePosition = 0,
                customPosition = 0,
                title = "Track",
                creator = "Artist",
                durationMs = 120_000,
                canonicalTrackUrl = "https://www.youtube.com/watch?v=track",
                matchSnapshotJson = null,
                mediaId = null,
                state = DynamicPlaylistEntryState.ACTIVE,
                archivedAt = null,
                lastSeenInRemoteAt = now,
            ),
        )
        val job = BatchJobEntity(
            jobId = "job-state-test",
            dynamicPlaylistId = playlistId,
            kind = BatchJobKind.INITIAL_IMPORT,
            status = BatchJobStatus.QUEUED,
            concurrencyLimit = 2,
            maxItemAttempts = 3,
            formatPreference = "audio_best",
            createdAt = now,
            updatedAt = now,
            lastError = null,
        )
        val item = BatchJobItemEntity(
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
        assertTrue(database.batchJobDao().createJobWithItems(job, listOf(item)))
        assertNotNull(database.batchJobDao().findActiveJob(playlistId))
        val persistedItem = database.batchJobDao().getJobItem(job.jobId, entryId)!!

        assertEquals(1, database.batchJobDao().claimItem(persistedItem.itemId, now))
        assertEquals(0, database.batchJobDao().claimItem(persistedItem.itemId, now))
        assertEquals(BatchJobItemStatus.DOWNLOADING, database.batchJobDao().getJobItem(job.jobId, entryId)?.status)
        assertEquals(1, database.batchJobDao().getJobItem(job.jobId, entryId)?.attemptCount)

        database.batchJobDao().recoverInterruptedItems(job.jobId)
        assertEquals(BatchJobItemStatus.QUEUED, database.batchJobDao().getJobItem(job.jobId, entryId)?.status)
        assertEquals(1, database.batchJobDao().claimItem(persistedItem.itemId, now + 1))
        assertEquals(2, database.batchJobDao().getJobItem(job.jobId, entryId)?.attemptCount)

        database.batchJobDao().updateItemProgress(
            persistedItem.itemId,
            BatchJobItemStatus.RETRY_WAIT,
            2,
            "TRANSIENT",
            "Temporary network error",
            now + 60_000,
        )
        assertEquals(0, database.batchJobDao().claimItem(persistedItem.itemId, now + 30_000))
        assertEquals(1, database.batchJobDao().claimItem(persistedItem.itemId, now + 60_001))
        database.batchJobDao().cancelNonTerminalItems(job.jobId)
        database.batchJobDao().releaseItemAfterCancellation(persistedItem.itemId)
        database.batchJobDao().updateJobStatus(
            job.jobId, BatchJobStatus.CANCELLED, now + 70_000, null,
        )
        database.batchJobDao().updateItemProgress(
            persistedItem.itemId, BatchJobItemStatus.QUEUED, 3, null, null, null,
        )
        database.batchJobDao().updateJobStatus(
            job.jobId, BatchJobStatus.QUEUED, now + 80_000, null,
        )
        assertEquals(BatchJobItemStatus.CANCELLED, database.batchJobDao().getJobItem(job.jobId, entryId)?.status)
        assertEquals(BatchJobStatus.CANCELLED, database.batchJobDao().getJob(job.jobId)?.status)
    }

    @Test
    fun interruptedMatchingStateReturnsToPending() = runBlocking {
        val now = System.currentTimeMillis()
        val playlistId = database.dynamicPlaylistDao().insertPlaylist(
            DynamicPlaylistEntity(
                provider = SourceProvider.SPOTIFY,
                remotePlaylistId = "spotify-state-test",
                canonicalUrl = "https://open.spotify.com/playlist/spotify-state-test",
                displayName = "Spotify State Test",
                directoryPath = context.cacheDir.absolutePath + "/spotify",
                orderedEnabled = true,
                dynamicSyncEnabled = false,
                createdAt = now,
                updatedAt = now,
                lastSuccessfulSyncAt = null,
            ),
        )
        val entryId = database.dynamicPlaylistDao().insertEntry(
            DynamicPlaylistEntryEntity(
                playlistId = playlistId,
                occurrenceKey = "spotify:spotify-state-test:track:0",
                providerTrackId = "track",
                duplicateOrdinal = 0,
                sourcePosition = 0,
                customPosition = 0,
                title = "Track",
                creator = "Artist",
                durationMs = null,
                canonicalTrackUrl = null,
                matchSnapshotJson = null,
                mediaId = null,
                state = DynamicPlaylistEntryState.ACTIVE,
                archivedAt = null,
                lastSeenInRemoteAt = now,
            ),
        )
        val job = BatchJobEntity(
            jobId = "job-match-test",
            dynamicPlaylistId = playlistId,
            kind = BatchJobKind.INITIAL_IMPORT,
            status = BatchJobStatus.RUNNING,
            concurrencyLimit = 1,
            maxItemAttempts = 3,
            formatPreference = "audio_best",
            createdAt = now,
            updatedAt = now,
            lastError = null,
        )
        val item = BatchJobItemEntity(
            jobId = job.jobId,
            entryId = entryId,
            status = BatchJobItemStatus.PENDING,
            attemptCount = 1,
            lastErrorCode = null,
            lastErrorMessage = null,
            nextRetryAt = null,
            selectedVideoId = null,
            selectedVideoCanonicalUrl = null,
            formatPreference = null,
            outputMediaId = null,
            outputPath = null,
        )
        assertTrue(database.batchJobDao().createJobWithItems(job, listOf(item)))
        val persistedItem = database.batchJobDao().getJobItem(job.jobId, entryId)!!
        assertEquals(1, database.batchJobDao().claimItem(persistedItem.itemId, now))
        database.batchJobDao().updateItemProgress(
            persistedItem.itemId, BatchJobItemStatus.MATCHING, 1, null, null, null,
        )
        database.batchJobDao().recoverInterruptedMatches(job.jobId)
        assertEquals(BatchJobItemStatus.PENDING, database.batchJobDao().getJobItem(job.jobId, entryId)?.status)
        assertEquals(0, database.batchJobDao().getJobItem(job.jobId, entryId)?.attemptCount)
    }
}
