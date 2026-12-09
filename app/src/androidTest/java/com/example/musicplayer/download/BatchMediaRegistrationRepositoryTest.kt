package com.example.musicplayer.download

// Context: Verifies media publication registration and occurrence links.

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.musicplayer.data.local.AppDatabase
import com.example.musicplayer.data.local.StorageScanner
import com.example.musicplayer.data.local.entity.BatchJobEntity
import com.example.musicplayer.data.local.entity.BatchJobItemEntity
import com.example.musicplayer.data.local.entity.BatchJobItemStatus
import com.example.musicplayer.data.local.entity.BatchJobKind
import com.example.musicplayer.data.local.entity.BatchJobStatus
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryEntity
import com.example.musicplayer.data.local.entity.DynamicPlaylistEntryState
import com.example.musicplayer.data.source.SourceProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BatchMediaRegistrationRepositoryTest {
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
    fun publishedFileRegistrationIsAtomicAndIdempotent() = runBlocking {
        val directory = File(context.cacheDir, "batch-registration-${UUID.randomUUID()}").apply { mkdirs() }
        val file = File(directory, "Track.mp3").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        try {
            val playlistId = insertPlaylist("playlist-a", directory)
            val entryId = insertEntry(playlistId, "occurrence-a")
            val jobId = insertJob(playlistId, "job-a", entryId)
            val repository = BatchMediaRegistrationRepository(database, StorageScanner(context))

            val first = repository.registerPublishedOutput(jobId, playlistId, entryId, file)
            file.writeBytes(byteArrayOf(4, 5, 6, 7))
            val repeated = repository.registerPublishedOutput(jobId, playlistId, entryId, file)

            assertEquals(first.id, repeated.id)
            assertEquals(1, database.mediaDao().getAll().size)
            assertEquals(first.id, database.dynamicPlaylistDao().getEntriesIncludingArchived(playlistId).single().mediaId)
            val item = database.batchJobDao().getJobItem(jobId, entryId)!!
            assertEquals(first.id, item.outputMediaId)
            assertEquals(file.canonicalPath, item.outputPath)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun failedBatchOwnershipRollsBackMediaAndOccurrenceMapping() = runBlocking {
        val firstDirectory = File(context.cacheDir, "batch-registration-a-${UUID.randomUUID()}").apply { mkdirs() }
        val secondDirectory = File(context.cacheDir, "batch-registration-b-${UUID.randomUUID()}").apply { mkdirs() }
        val file = File(firstDirectory, "Track.mp3").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        try {
            val firstPlaylistId = insertPlaylist("playlist-first", firstDirectory)
            val firstEntryId = insertEntry(firstPlaylistId, "occurrence-first")
            insertJob(firstPlaylistId, "job-first", firstEntryId)

            val secondPlaylistId = insertPlaylist("playlist-second", secondDirectory)
            val secondEntryId = insertEntry(secondPlaylistId, "occurrence-second")
            val secondJobId = insertJob(secondPlaylistId, "job-second", secondEntryId)

            val repository = BatchMediaRegistrationRepository(database, StorageScanner(context))
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking {
                    repository.registerPublishedOutput(
                        secondJobId,
                        firstPlaylistId,
                        firstEntryId,
                        file,
                    )
                }
            }

            assertEquals(0, database.mediaDao().getAll().size)
            assertEquals(
                null,
                database.dynamicPlaylistDao().getEntriesIncludingArchived(firstPlaylistId).single().mediaId,
            )
            assertEquals(
                null,
                database.batchJobDao().getJobItem(secondJobId, secondEntryId)?.outputMediaId,
            )
        } finally {
            firstDirectory.deleteRecursively()
            secondDirectory.deleteRecursively()
        }
    }

    private suspend fun insertPlaylist(remoteId: String, directory: File): Long {
        val now = System.currentTimeMillis()
        return database.dynamicPlaylistDao().insertPlaylist(
            DynamicPlaylistEntity(
                provider = SourceProvider.SPOTIFY,
                remotePlaylistId = remoteId,
                canonicalUrl = "https://open.spotify.com/playlist/$remoteId",
                displayName = remoteId,
                directoryPath = directory.canonicalPath,
                orderedEnabled = true,
                dynamicSyncEnabled = false,
                createdAt = now,
                updatedAt = now,
                lastSuccessfulSyncAt = null,
            ),
        )
    }

    private suspend fun insertEntry(playlistId: Long, occurrenceKey: String): Long =
        database.dynamicPlaylistDao().insertEntry(
            DynamicPlaylistEntryEntity(
                playlistId = playlistId,
                occurrenceKey = occurrenceKey,
                providerTrackId = occurrenceKey,
                duplicateOrdinal = 0,
                sourcePosition = 0,
                customPosition = 0,
                title = "Track",
                creator = "Artist",
                durationMs = 1000L,
                canonicalTrackUrl = null,
                matchSnapshotJson = null,
                mediaId = null,
                state = DynamicPlaylistEntryState.ACTIVE,
                archivedAt = null,
                lastSeenInRemoteAt = System.currentTimeMillis(),
            ),
        )

    private suspend fun insertJob(playlistId: Long, jobId: String, entryId: Long): String {
        val now = System.currentTimeMillis()
        val job = BatchJobEntity(
            jobId = jobId,
            dynamicPlaylistId = playlistId,
            kind = BatchJobKind.INITIAL_IMPORT,
            status = BatchJobStatus.QUEUED,
            concurrencyLimit = 1,
            maxItemAttempts = 3,
            formatPreference = "AUDIO",
            createdAt = now,
            updatedAt = now,
            lastError = null,
        )
        val item = BatchJobItemEntity(
            jobId = jobId,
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
        check(database.batchJobDao().createJobWithItems(job, listOf(item)))
        return jobId
    }
}
