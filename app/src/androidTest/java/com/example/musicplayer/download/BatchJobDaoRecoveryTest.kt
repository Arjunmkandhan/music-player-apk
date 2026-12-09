package com.example.musicplayer.download

// Context: Verifies persisted batch recovery across interrupted work.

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
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BatchJobDaoRecoveryTest {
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
    fun cancellationDoesNotOverwriteAnAlreadyCompletedJob() = runBlocking {
        val (job, items) = createFixture(
            jobStatus = BatchJobStatus.COMPLETED,
            itemStatuses = listOf(BatchJobItemStatus.SUCCEEDED),
        )

        assertFalse(database.batchJobDao().cancelJobIfActive(job.jobId, System.currentTimeMillis()))
        assertEquals(BatchJobStatus.COMPLETED, database.batchJobDao().getJob(job.jobId)?.status)
        assertEquals(BatchJobItemStatus.SUCCEEDED, database.batchJobDao().getJobItem(job.jobId, items.single().entryId)?.status)
    }

    @Test
    fun cancellingAnActiveJobAtomicallyCancelsOnlyNonTerminalItems() = runBlocking {
        val (job, items) = createFixture(
            jobStatus = BatchJobStatus.RUNNING,
            itemStatuses = listOf(BatchJobItemStatus.SUCCEEDED, BatchJobItemStatus.DOWNLOADING),
        )

        assertTrue(database.batchJobDao().cancelJobIfActive(job.jobId, System.currentTimeMillis()))
        assertEquals(BatchJobStatus.CANCELLED, database.batchJobDao().getJob(job.jobId)?.status)
        assertEquals(BatchJobItemStatus.SUCCEEDED, database.batchJobDao().getJobItem(job.jobId, items[0].entryId)?.status)
        assertEquals(BatchJobItemStatus.CANCELLED, database.batchJobDao().getJobItem(job.jobId, items[1].entryId)?.status)
    }

    @Test
    fun restartingJobResetsEveryUnsuccessfulItemButPreservesSuccessfulItems() = runBlocking {
        val (job, _) = createFixture(
            jobStatus = BatchJobStatus.COMPLETED_WITH_ERRORS,
            itemStatuses = listOf(
                BatchJobItemStatus.SUCCEEDED,
                BatchJobItemStatus.FAILED,
                BatchJobItemStatus.CANCELLED,
                BatchJobItemStatus.AWAITING_SELECTION,
                BatchJobItemStatus.SKIPPED,
            ),
        )

        database.batchJobDao().resetItemsForJobRestart(job.jobId)
        val refreshed = database.batchJobDao().getJobItems(job.jobId)

        assertEquals(BatchJobItemStatus.SUCCEEDED, refreshed[0].status)
        assertEquals(
            listOf(
                BatchJobItemStatus.QUEUED,
                BatchJobItemStatus.QUEUED,
                BatchJobItemStatus.QUEUED,
                BatchJobItemStatus.QUEUED,
            ),
            refreshed.drop(1).map { it.status },
        )
        assertTrue(refreshed.drop(1).all {
            it.lastErrorCode == null && it.lastErrorMessage == null && it.nextRetryAt == null
        })
        assertEquals(0, refreshed[1].attemptCount)
    }

    @Test
    fun retryFailedItemsLeavesSuccessfulAndAwaitingSelectionItemsUntouched() = runBlocking {
        val (job, _) = createFixture(
            jobStatus = BatchJobStatus.COMPLETED_WITH_ERRORS,
            itemStatuses = listOf(
                BatchJobItemStatus.SUCCEEDED,
                BatchJobItemStatus.FAILED,
                BatchJobItemStatus.AWAITING_SELECTION,
                BatchJobItemStatus.FAILED,
            ),
        )

        assertEquals(2, database.batchJobDao().resetFailedItemsForRetry(job.jobId))
        val refreshed = database.batchJobDao().getJobItems(job.jobId)

        assertEquals(
            listOf(
                BatchJobItemStatus.SUCCEEDED,
                BatchJobItemStatus.QUEUED,
                BatchJobItemStatus.AWAITING_SELECTION,
                BatchJobItemStatus.QUEUED,
            ),
            refreshed.map { it.status },
        )
        assertTrue(refreshed.filter { it.status == BatchJobItemStatus.QUEUED }.all {
            it.attemptCount == 0 && it.lastErrorCode == null &&
                it.lastErrorMessage == null && it.nextRetryAt == null
        })
    }

    @Test
    fun resumingRateLimitDoesNotClearTransientRetryDeadline() = runBlocking {
        val (job, items) = createFixture(
            jobStatus = BatchJobStatus.PAUSED_RATE_LIMITED,
            itemStatuses = listOf(BatchJobItemStatus.RETRY_WAIT, BatchJobItemStatus.RETRY_WAIT),
        )

        assertEquals(1, database.batchJobDao().resumeRateLimitedItems(job.jobId))
        val resumed = database.batchJobDao().getJobItems(job.jobId)

        assertEquals(BatchJobItemStatus.QUEUED, resumed[0].status)
        assertEquals(null, resumed[0].nextRetryAt)
        assertEquals(null, resumed[0].lastErrorCode)

        assertEquals(BatchJobItemStatus.RETRY_WAIT, resumed[1].status)
        assertEquals(items[1].nextRetryAt, resumed[1].nextRetryAt)
        assertEquals("TRANSIENT", resumed[1].lastErrorCode)
    }

    private suspend fun createFixture(
        jobStatus: BatchJobStatus,
        itemStatuses: List<BatchJobItemStatus>,
    ): Pair<BatchJobEntity, List<BatchJobItemEntity>> {
        val now = System.currentTimeMillis()
        val suffix = UUID.randomUUID().toString()
        val playlistId = database.dynamicPlaylistDao().insertPlaylist(
            DynamicPlaylistEntity(
                provider = SourceProvider.YOUTUBE,
                remotePlaylistId = "PL-recovery-$suffix",
                canonicalUrl = "https://www.youtube.com/playlist?list=PL-recovery-$suffix",
                displayName = "Recovery Test",
                directoryPath = context.cacheDir.absolutePath + "/batch-recovery-$suffix",
                orderedEnabled = true,
                dynamicSyncEnabled = false,
                createdAt = now,
                updatedAt = now,
                lastSuccessfulSyncAt = null,
            ),
        )
        val entryIds = itemStatuses.mapIndexed { index, _ ->
            database.dynamicPlaylistDao().insertEntry(
                DynamicPlaylistEntryEntity(
                    playlistId = playlistId,
                    occurrenceKey = "youtube:PL-recovery:$suffix:$index",
                    providerTrackId = "track-$index",
                    duplicateOrdinal = 0,
                    sourcePosition = index,
                    customPosition = index,
                    title = "Track $index",
                    creator = "Artist",
                    durationMs = 120_000,
                    canonicalTrackUrl = "https://www.youtube.com/watch?v=track-$index",
                    matchSnapshotJson = null,
                    mediaId = null,
                    state = DynamicPlaylistEntryState.ACTIVE,
                    archivedAt = null,
                    lastSeenInRemoteAt = now,
                ),
            )
        }
        val job = BatchJobEntity(
            jobId = "job-recovery-$suffix",
            dynamicPlaylistId = playlistId,
            kind = BatchJobKind.INITIAL_IMPORT,
            status = jobStatus,
            concurrencyLimit = 2,
            maxItemAttempts = 3,
            formatPreference = "audio_best",
            createdAt = now,
            updatedAt = now,
            lastError = null,
        )
        val items = itemStatuses.mapIndexed { index, status ->
            val rateLimited = status == BatchJobItemStatus.RETRY_WAIT && index == 0
            BatchJobItemEntity(
                jobId = job.jobId,
                entryId = entryIds[index],
                status = status,
                attemptCount = if (status == BatchJobItemStatus.RETRY_WAIT) 1 else 0,
                lastErrorCode = if (status != BatchJobItemStatus.RETRY_WAIT) null
                    else if (rateLimited) "RATE_LIMITED" else "TRANSIENT",
                lastErrorMessage = if (status != BatchJobItemStatus.RETRY_WAIT) null
                    else if (rateLimited) "Provider cooldown" else "Temporary network error",
                nextRetryAt = if (status == BatchJobItemStatus.RETRY_WAIT) now + (index + 1) * 60_000L else null,
                selectedVideoId = null,
                selectedVideoCanonicalUrl = null,
                formatPreference = null,
                outputMediaId = null,
                outputPath = null,
            )
        }
        assertTrue(database.batchJobDao().createJobWithItems(job, items))
        return job to database.batchJobDao().getJobItems(job.jobId)
    }
}
